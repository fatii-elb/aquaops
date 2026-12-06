package ma.aquaops.incidents.stats;

import java.time.Instant;
import java.util.Locale;
import ma.aquaops.incidents.incident.Priority;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * T-10 : GET /api/incidents/stats/dashboard?zoneId=&type=&priority=&from=&to=
 * Lecture seule, appele par dashboard-service. Chemin distinct de GET /api/incidents/stats (T-13, E4).
 */
@RestController
@RequestMapping("/api/incidents/stats/dashboard")
public class IncidentDashboardStatsController {

    private final IncidentStatsRepository repository;

    public IncidentDashboardStatsController(IncidentStatsRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public IncidentDashboardStats dashboard(
            @RequestParam(name = "zoneId", required = false) Long zoneId,
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "priority", required = false) String priority,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from doit preceder to");
        }
        return repository.compute(new IncidentStatsFilter(zoneId, blankToNull(type), parsePriority(priority), from, to));
    }

    private static String parsePriority(String priority) {
        String value = blankToNull(priority);
        if (value == null) {
            return null;
        }
        try {
            return Priority.valueOf(value.toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "priority doit valoir LOW, MEDIUM, HIGH ou CRITICAL");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
