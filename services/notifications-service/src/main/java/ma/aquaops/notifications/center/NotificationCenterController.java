package ma.aquaops.notifications.center;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * API du centre de notifications (T-11). Jeton Keycloak obligatoire ; chaque reponse ne contient que ce que
 * l'utilisateur a le droit de voir, avec son propre etat de lecture.
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationCenterController {

    private static final Set<String> TYPES = Set.of("INCIDENT_CREATED", "INCIDENT_CONFIRMED", "INCIDENT_ASSIGNED",
        "INCIDENT_STATUS_CHANGED", "INCIDENT_RESOLVED", "INCIDENT_CLOSED", NotificationFactory.TYPE_ANOMALY, "MANUAL_MESSAGE", "INTERVENTION_ASSIGNED");
    private static final Set<String> SEVERITIES = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL", "UNKNOWN");
    private static final Set<String> CATEGORIES = Set.of("INCIDENT", "ANOMALY", "MESSAGE");

    private final NotificationCenterService service;

    public NotificationCenterController(NotificationCenterService service) {
        this.service = service;
    }

    @GetMapping
    public NotificationPage list(Authentication auth,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<String> type,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) List<String> severity,
            @RequestParam(required = false) Boolean read,
            @RequestParam(required = false) Integer zoneId,
            @RequestParam(required = false) Integer incidentId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "occurredAt,desc") String sort) {
        NotificationQuery query = query(q, type, category, severity, read, zoneId, incidentId, from, to);
        if (page < 0 || size < 1 || size > NotificationCenterService.MAX_PAGE_SIZE) {
            throw bad("page >= 0 et 1 <= size <= " + NotificationCenterService.MAX_PAGE_SIZE);
        }
        return service.list(Viewers.from(auth), query, page, size, sort);
    }

    @GetMapping("/summary")
    public NotificationSummary summary(Authentication auth) {
        return service.summary(Viewers.from(auth));
    }

    @GetMapping("/{id:\\d+}")
    public NotificationDto detail(Authentication auth, @PathVariable long id) {
        return service.detail(Viewers.from(auth), id).orElseThrow(NotificationCenterController::notFound);
    }

    @PutMapping("/{id:\\d+}/read")
    public NotificationDto markRead(Authentication auth, @PathVariable long id) {
        return service.setRead(Viewers.from(auth), id, true).orElseThrow(NotificationCenterController::notFound);
    }

    @DeleteMapping("/{id:\\d+}/read")
    public NotificationDto markUnread(Authentication auth, @PathVariable long id) {
        return service.setRead(Viewers.from(auth), id, false).orElseThrow(NotificationCenterController::notFound);
    }

    /** Tout marquer comme lu ; les filtres facultatifs restreignent l'action (par exemple aux critiques). */
    @PostMapping("/read-all")
    public Map<String, Integer> markAllRead(Authentication auth,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<String> type,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) List<String> severity,
            @RequestParam(required = false) Integer zoneId,
            @RequestParam(required = false) Integer incidentId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        NotificationQuery query = query(q, type, category, severity, null, zoneId, incidentId, from, to);
        return Map.of("updated", service.markAllRead(Viewers.from(auth), query));
    }

    private static NotificationQuery query(String q, List<String> type, String category, List<String> severity,
            Boolean read, Integer zoneId, Integer incidentId, String from, String to) {
        List<String> types = type == null ? List.of() : type;
        List<String> severities = severity == null ? List.of() : severity;
        if (!TYPES.containsAll(types)) {
            throw bad("type inconnu ; valeurs : " + TYPES);
        }
        if (!SEVERITIES.containsAll(severities)) {
            throw bad("severity inconnue ; valeurs : " + SEVERITIES);
        }
        if (category != null && !category.isBlank() && !CATEGORIES.contains(category)) {
            throw bad("category inconnue ; valeurs : " + CATEGORIES);
        }
        if (q != null && q.length() > 100) {
            throw bad("q : 100 caracteres au plus");
        }
        Instant fromInstant = instant("from", from);
        Instant toInstant = instant("to", to);
        if (fromInstant != null && toInstant != null && !fromInstant.isBefore(toInstant)) {
            throw bad("from doit etre anterieur a to");
        }
        return new NotificationQuery(q, types, category, severities, read, zoneId, incidentId, fromInstant, toInstant);
    }

    private static Instant instant(String name, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            throw bad(name + " : date ISO 8601 attendue (ex. 2026-12-05T10:00:00Z)");
        }
    }

    private static ResponseStatusException bad(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification introuvable");
    }
}
