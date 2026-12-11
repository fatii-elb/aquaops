package ma.aquaops.assets.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.Duration;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.util.List;
import ma.aquaops.assets.audit.AuditService;
import ma.aquaops.assets.model.Intervention;
import ma.aquaops.assets.model.InterventionStatus;
import ma.aquaops.assets.repository.InterventionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Assure la mission associée à une affectation métier. Compatible avec une mission planifiée existante. */
@RestController
@RequestMapping("/api/assets/interventions")
public class IncidentMissionController {
    private final InterventionRepository repo;
    private final AuditService audit;
    private final ma.aquaops.assets.kafka.MissionNoticeQueue notices;
    private final UserManagementController directory;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private final String incidentsUrl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public IncidentMissionController(InterventionRepository repo, AuditService audit,
            UserManagementController directory, PlatformTransactionManager transactions, JsonMapper json,
            ma.aquaops.assets.kafka.MissionNoticeQueue notices,
            @Value("${AQUAOPS_INCIDENTS_URL:http://localhost:8084}") String incidentsUrl) {
        this.repo = repo; this.audit = audit; this.directory = directory; this.notices = notices;
        this.tx = new TransactionTemplate(transactions); this.json = json; this.incidentsUrl = incidentsUrl.replaceAll("/+$", "");
    }

    public record MissionRequest(@NotBlank @Size(max=128) String technician) {}

    public record MissionResult(JsonNode incident, Intervention intervention) {}

    @PutMapping("/incident/{incidentId}/mission")
    public synchronized MissionResult ensure(@PathVariable Long incidentId, @Valid @RequestBody MissionRequest request,
                                          JwtAuthenticationToken actor) {
        if (incidentId == null || incidentId < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Incident invalide");
        String recipientId = directory.requireTechnician(actor, request.technician());
        String technician = request.technician();
        JsonNode incident = incidentRequest(incidentId, "GET", null, actor);
        String currentStatus = incident.path("status").asString("");
        if (!"CONFIRMED".equals(currentStatus) && !("ASSIGNED".equals(currentStatus)
                && technician.equals(incident.path("assignee").asString(""))))
            throw conflict("Incident non confirmé ou affecté à un autre technicien");
        // Refuser les conflits connus avant de modifier le service Incidents.
        tx.executeWithoutResult(status -> checkExisting(repo.findByIncidentId(incidentId), technician));
        if ("CONFIRMED".equals(currentStatus)) {
            String username = actor.getToken().getClaimAsString("preferred_username");
            if (username == null || username.isBlank()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Auteur non identifié");
            incident = incidentRequest(incidentId, "PUT", Map.of("status", "ASSIGNED", "assignee", technician, "actor", username), actor);
        }
        if (!"ASSIGNED".equals(incident.path("status").asString("")) || !technician.equals(incident.path("assignee").asString("")))
            throw conflict("Affectation incident non confirmée");
        // Deux bases distinctes : si cette transaction échoue, le même appel reprend l'incident déjà affecté.
        // Le verrou couvre aussi le commit. Limite : un seul réplica Assets pour ce correctif de recette.
        Intervention mission = tx.execute(status -> {
            List<Intervention> all = repo.findByIncidentId(incidentId);
            checkExisting(all, technician);
            List<Intervention> active = all.stream().filter(i -> i.status != InterventionStatus.DONE).toList();
            Intervention item;
            if (active.isEmpty()) {
                if (!all.isEmpty()) throw conflict("Une mission terminée existe déjà : vérifier l'incident");
                item = new Intervention();
                item.incidentId = incidentId; item.status = InterventionStatus.PLANNED; item.createdAt = Instant.now();
            } else {
                item = active.get(0);
                if (request.technician().equals(item.assignedTo)) return item;
                if (item.status != InterventionStatus.PLANNED || (item.assignedTo != null && !item.assignedTo.isBlank()))
                    throw conflict("Mission déjà affectée à un autre technicien : arbitrage nécessaire");
            }
            item.assignedTo = request.technician();
            if (item.team == null || item.team.isBlank()) item.team = "Maintenance hydraulique";
            Intervention saved = repo.saveAndFlush(item);
            audit.record("ASSIGN", "INTERVENTION", saved.id, "incident " + incidentId + ", technicien " + saved.assignedTo);
            notices.enqueue(saved, actor.getToken().getClaimAsString("preferred_username"), recipientId);
            return saved;
        });
        return new MissionResult(incident, mission);
    }

    private static void checkExisting(List<Intervention> all, String technician) {
        List<Intervention> active = all.stream().filter(i -> i.status != InterventionStatus.DONE).toList();
        if (active.size() > 1) throw conflict("Plusieurs missions actives : arbitrage nécessaire");
        if (active.isEmpty() && !all.isEmpty()) throw conflict("Une mission terminée existe déjà");
        if (active.size() == 1) {
            Intervention item = active.get(0);
            if (!technician.equals(item.assignedTo) && (item.status != InterventionStatus.PLANNED || (item.assignedTo != null && !item.assignedTo.isBlank())))
                throw conflict("Mission déjà affectée à un autre technicien : arbitrage nécessaire");
        }
    }

    private JsonNode incidentRequest(Long id, String method, Object body, JwtAuthenticationToken actor) {
        try {
            var request = HttpRequest.newBuilder(URI.create(incidentsUrl + "/api/incidents/" + id))
                .timeout(Duration.ofSeconds(15)).header("Authorization", "Bearer " + actor.getToken().getTokenValue())
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Incident introuvable");
            if (response.statusCode() == 400 || response.statusCode() == 409) throw conflict("Transition incident refusée : actualisez");
            if (response.statusCode() == 401 || response.statusCode() == 403) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Accès incident refusé");
            if (response.statusCode() != 200) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Service incidents indisponible");
            return json.readTree(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Communication incidents interrompue");
        } catch (java.io.IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Service incidents injoignable");
        }
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
