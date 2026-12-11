package ma.aquaops.notifications.center;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Messages privés : l'expéditeur provient exclusivement du JWT. */
@RestController
@RequestMapping("/api/notifications/messages")
public class CommunicationController {
    static final Set<String> ROLES = Set.of("administrateur", "superviseur", "operateur", "technicien");
    private final NotificationCenterService service;
    private final JsonMapper json;
    private final String assets;
    private final String incidents;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public CommunicationController(NotificationCenterService service, JsonMapper json,
            @Value("${AQUAOPS_ASSETS_URL:http://assets:8082}") String assets,
            @Value("${AQUAOPS_INCIDENTS_URL:http://incidents:8084}") String incidents) {
        this.service = service; this.json = json; this.assets = assets; this.incidents = incidents;
    }

    public record Contact(String id, String username, String firstName, String lastName, List<String> roles) {}
    public record Message(String recipientId, String recipientRole, String title, String message, String severity, Integer incidentId) {}
    public record Sent(Long id, String recipient, String title, String message, Integer incidentId, Instant at) {}
    public record SentPage(List<Sent> content, boolean hasMore) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Integer> send(@RequestBody Message request, JwtAuthenticationToken auth) {
        Viewer sender = Viewers.from(auth);
        if (!valid(sender.userId(), 100) || !valid(sender.username(), 100) || request == null || !valid(request.title(), 200) || !valid(request.message(), 1000)
                || request.severity() == null || !Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL").contains(request.severity())
                || (request.recipientId() == null) == (request.recipientRole() == null)
                || (request.recipientRole() != null && !ROLES.contains(request.recipientRole()))
                || (request.incidentId() != null && request.incidentId() <= 0))
            throw bad("Message ou destinataire invalide");
        // L'annuaire valide aussi le compte expéditeur en temps réel.
        List<Contact> contacts = directory(auth);
        List<Contact> targets = contacts.stream().filter(c -> !c.id().equals(sender.userId()))
            .filter(c -> request.recipientId() != null ? c.id().equals(request.recipientId()) : c.roles().contains(request.recipientRole())).toList();
        Integer zoneId = null;
        if (request.incidentId() != null) {
            JsonNode incident = get(incidents + "/api/incidents/" + request.incidentId(), auth);
            if (!incident.path("id").isIntegralNumber() || incident.path("id").asInt() != request.incidentId())
                throw bad("Incident invalide");
            String assignee = incident.path("assignee").asString("");
            if (!sender.seesEverything() && !assignee.equals(sender.username()))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Incident non accessible");
            targets = targets.stream().filter(c -> c.roles().stream().anyMatch(Viewer.FULL_ACCESS::contains)
                || assignee.equals(c.username())).toList();
            if (incident.path("zoneId").isIntegralNumber()) zoneId = incident.path("zoneId").asInt();
        }
        if (targets.isEmpty() || targets.size() > 100) throw bad("Aucun destinataire autorisé, ou groupe trop grand (100 maximum)");
        return Map.of("sent", service.sendManual(sender, targets, request, zoneId));
    }

    @GetMapping("/sent")
    public SentPage sent(JwtAuthenticationToken auth, @RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) Integer incidentId) {
        if (page < 0 || page > 10000) throw bad("Page invalide");
        return service.sent(Viewers.from(auth), incidentId, page);
    }

    private List<Contact> directory(JwtAuthenticationToken auth) {
        JsonNode raw = get(assets + "/api/assets/users/contacts", auth);
        if (!raw.isArray()) throw unavailable();
        List<Contact> result = new ArrayList<>();
        for (JsonNode item : raw) {
            List<String> roles = new ArrayList<>();
            for (JsonNode role : item.path("roles")) if (ROLES.contains(role.asString(""))) roles.add(role.asString(""));
            String id = item.path("id").asString("");
            String name = item.path("username").asString("");
            if (!id.isBlank() && id.length() <= 100 && !name.isBlank() && name.length() <= 100 && !roles.isEmpty())
                result.add(new Contact(id, name, item.path("firstName").asString(""), item.path("lastName").asString(""), List.copyOf(roles)));
        }
        return result;
    }

    private JsonNode get(String url, JwtAuthenticationToken auth) {
        try {
            var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer " + auth.getToken().getTokenValue()).GET().build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 401 || response.statusCode() == 403)
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Accès refusé");
            if (response.statusCode() == 404) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ressource introuvable");
            if (response.statusCode() != 200) throw unavailable();
            return json.readTree(response.body());
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw unavailable(); }
        catch (java.io.IOException e) { throw unavailable(); }
    }
    private static boolean valid(String s, int max) { return s != null && !s.isBlank() && s.trim().length() <= max; }
    private static ResponseStatusException bad(String text) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, text); }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Service de communication indisponible"); }
}
