package ma.aquaops.detection.stats;

import java.time.Instant;
import java.util.Locale;
import ma.aquaops.detection.anomaly.Severity;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * T-10 : GET /api/detection/anomalies/stats/dashboard?zoneId=&type=&severity=&from=&to=
 * Lecture seule, quatre roles : deja couvert par la regle GET /api/detection/anomalies/** de SecurityConfig.
 * Chemin distinct de GET /api/detection/anomalies/stats (T-14, E4).
 */
@RestController
@RequestMapping("/api/detection/anomalies/stats/dashboard")
public class AnomalyStatsController {

    private final AnomalyStatsService service;

    public AnomalyStatsController(AnomalyStatsService service) {
        this.service = service;
    }

    @GetMapping
    public AnomalyDashboardStats dashboard(
            @RequestParam(required = false) Integer zoneId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from doit preceder to");
        }
        return service.compute(new AnomalyStatsFilter(zoneId, blankToNull(type), parseSeverity(severity), from, to));
    }

    private static Severity parseSeverity(String severity) {
        String value = blankToNull(severity);
        if (value == null) {
            return null;
        }
        try {
            return Severity.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "severity doit valoir LOW, MEDIUM, HIGH ou CRITICAL");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
