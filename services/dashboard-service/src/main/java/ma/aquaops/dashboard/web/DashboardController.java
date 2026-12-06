package ma.aquaops.dashboard.web;

import java.time.Instant;
import java.util.List;
import ma.aquaops.dashboard.client.Downstream;
import ma.aquaops.dashboard.service.DashboardOverview;
import ma.aquaops.dashboard.service.DashboardService;
import ma.aquaops.dashboard.service.SensorStatus;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * T-10 : API du Dashboard, en lecture seule.
 *   GET /api/dashboard/overview?zoneId=&type=&severity=&from=&to=   KPI, statistiques, etat des zones
 *   GET /api/dashboard/sensors?zoneId=                              etat et derniere mesure de chaque capteur
 *   GET /api/dashboard/series?type=&zoneId=&sensorId=&from=&to=&points=   serie agregee (PRESSURE, FLOW, LEVEL)
 * Periode par defaut : les 24 dernieres heures. Dates ISO 8601 (UTC).
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardService service;

    public DashboardController(DashboardService service) {
        this.service = service;
    }

    @GetMapping("/overview")
    public DashboardOverview overview(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long zoneId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return service.overview(service.filter(zoneId, type, severity, from, to), jwt.getTokenValue());
    }

    @GetMapping("/sensors")
    public List<SensorStatus> sensors(@AuthenticationPrincipal Jwt jwt,
                                      @RequestParam(required = false) Long zoneId) {
        return service.sensors(zoneId, jwt.getTokenValue());
    }

    @GetMapping("/series")
    public Downstream.Series series(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam String type,
            @RequestParam(required = false) Long zoneId,
            @RequestParam(required = false) Long sensorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "120") int points) {
        return service.series(type, zoneId, sensorId, from, to, points, jwt.getTokenValue());
    }
}
