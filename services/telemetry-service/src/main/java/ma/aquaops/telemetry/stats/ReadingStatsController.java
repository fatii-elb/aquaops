package ma.aquaops.telemetry.stats;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * T-10 : statistiques de telemetrie pour le Dashboard (lecture seule).
 *   GET /api/telemetry/stats/latest?zoneId=            derniere mesure de chaque capteur
 *   GET /api/telemetry/stats/series?type=&zoneId=&sensorId=&from=&to=&points=
 *       serie agregee cote base : au plus « points » points (1 a 500, 120 par defaut), periode de 31 jours au plus.
 */
@RestController
@RequestMapping("/api/telemetry/stats")
public class ReadingStatsController {

    static final int MAX_POINTS = 500;
    static final Duration MAX_RANGE = Duration.ofDays(31);
    private static final Set<String> NUMERIC_TYPES = Set.of("PRESSURE", "FLOW", "LEVEL");

    private final ReadingStatsRepository repository;

    public ReadingStatsController(ReadingStatsRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/latest")
    public List<LatestReading> latest(@RequestParam(name = "zoneId", required = false) Long zoneId) {
        return repository.latest(zoneId);
    }

    @GetMapping("/series")
    public ReadingSeries series(
            @RequestParam("type") String type,
            @RequestParam(name = "zoneId", required = false) Long zoneId,
            @RequestParam(name = "sensorId", required = false) Long sensorId,
            @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(name = "points", defaultValue = "120") int points) {
        String wanted = type.trim().toUpperCase(Locale.ROOT);
        if (!NUMERIC_TYPES.contains(wanted)) {
            throw bad("type doit valoir PRESSURE, FLOW ou LEVEL");
        }
        if (!from.isBefore(to)) {
            throw bad("from doit preceder to");
        }
        if (Duration.between(from, to).compareTo(MAX_RANGE) > 0) {
            throw bad("periode de 31 jours au plus");
        }
        if (points < 1 || points > MAX_POINTS) {
            throw bad("points entre 1 et " + MAX_POINTS);
        }
        long step = stepSeconds(from, to, points);
        return new ReadingSeries(wanted, zoneId, sensorId, from, to, step,
                repository.series(wanted, zoneId, sensorId, from, to, step));
    }

    /** Pas (secondes entieres, 1 au minimum) tel que la periode tienne en « points » tranches au plus. */
    static long stepSeconds(Instant from, Instant to, int points) {
        long range = Duration.between(from, to).toSeconds();
        return Math.max(1, (range + points - 1) / points);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
