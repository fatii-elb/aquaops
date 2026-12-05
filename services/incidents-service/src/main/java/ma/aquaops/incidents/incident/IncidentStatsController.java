package ma.aquaops.incidents.incident;

import java.time.Instant;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** T-13 : GET /api/incidents/stats?from=&to= (dates ISO 8601, UTC, facultatives). */
@RestController
@RequestMapping("/api/incidents/stats")
public class IncidentStatsController {

    private final IncidentStatsService service;

    public IncidentStatsController(IncidentStatsService service) {
        this.service = service;
    }

    @GetMapping
    public IncidentStats stats(
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return service.stats(from, to);
    }
}
