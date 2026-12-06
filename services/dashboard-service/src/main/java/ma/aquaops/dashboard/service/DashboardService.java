package ma.aquaops.dashboard.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.function.Supplier;
import ma.aquaops.dashboard.client.Downstream;
import ma.aquaops.dashboard.client.DownstreamClient;
import ma.aquaops.dashboard.config.DashboardProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

/**
 * T-10 : lit en parallele les services (actifs, incidents, detection, telemetrie) et assemble le Dashboard.
 * Lecture seule. Une source en panne n'empeche pas les autres d'etre affichees ; si toutes sont en panne : 502.
 */
@Service
public class DashboardService {

    private static final Logger log = LoggerFactory.getLogger(DashboardService.class);
    static final Set<String> SEVERITIES = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");
    static final Set<String> SERIES_TYPES = Set.of("PRESSURE", "FLOW", "LEVEL");

    private final DownstreamClient client;
    private final DashboardProperties props;
    private final ExecutorService executor;
    private final Clock clock;

    public DashboardService(DownstreamClient client, DashboardProperties props, ExecutorService dashboardExecutor,
                            Clock clock) {
        this.client = client;
        this.props = props;
        this.executor = dashboardExecutor;
        this.clock = clock;
    }

    /** Valide les filtres et applique la periode par defaut (dernieres defaultPeriodHours heures). */
    public DashboardFilter filter(Long zoneId, String type, String severity, Instant from, Instant to) {
        Instant end = to != null ? to : clock.instant();
        Instant start = from != null ? from : end.minus(Duration.ofHours(props.defaultPeriodHours()));
        if (!start.isBefore(end)) {
            throw bad("from doit preceder to");
        }
        if (Duration.between(start, end).compareTo(Duration.ofDays(props.maxPeriodDays())) > 0) {
            throw bad("periode de " + props.maxPeriodDays() + " jours au plus");
        }
        String sev = blankToNull(severity);
        if (sev != null) {
            sev = sev.toUpperCase(Locale.ROOT);
            if (!SEVERITIES.contains(sev)) {
                throw bad("severity doit valoir LOW, MEDIUM, HIGH ou CRITICAL");
            }
        }
        String t = blankToNull(type);
        if (t != null && !t.matches("[A-Z_]{1,40}")) {
            throw bad("type invalide");
        }
        return new DashboardFilter(zoneId, t, sev, start, end);
    }

    public DashboardOverview overview(DashboardFilter f, String token) {
        CompletableFuture<Fetched<List<Downstream.Zone>>> zones = async("assets", () -> client.zones(token));
        CompletableFuture<Fetched<List<Downstream.Sensor>>> sensors = async("assets", () -> client.sensors(token));
        CompletableFuture<Fetched<List<Downstream.Tank>>> tanks = async("assets", () -> client.tanks(token));
        CompletableFuture<Fetched<Downstream.IncidentStats>> incidents =
                async("incidents", () -> client.incidentStats(f, token));
        CompletableFuture<Fetched<Downstream.AnomalyStats>> anomalies =
                async("detection", () -> client.anomalyStats(f, token));
        CompletableFuture<Fetched<List<Downstream.LatestReading>>> latest =
                async("telemetry", () -> client.latestReadings(f.zoneId(), token));

        DashboardOverview overview = OverviewAssembler.assemble(f, clock.instant(), props.silenceSeconds(),
                zones.join(), sensors.join(), incidents.join(), anomalies.join(), latest.join(), tanks.join(),
                props.waterQuality());
        if (overview.sources().values().stream().noneMatch(s -> "UP".equals(s.status()))) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "aucun service ne repond");
        }
        return overview;
    }

    public List<SensorStatus> sensors(Long zoneId, String token) {
        DashboardFilter f = filter(zoneId, null, null, null, null);
        CompletableFuture<Fetched<List<Downstream.Sensor>>> sensors = async("assets", () -> client.sensors(token));
        CompletableFuture<Fetched<List<Downstream.LatestReading>>> latest =
                async("telemetry", () -> client.latestReadings(zoneId, token));
        CompletableFuture<Fetched<Downstream.AnomalyStats>> anomalies =
                async("detection", () -> client.anomalyStats(f, token));
        Fetched<List<Downstream.Sensor>> s = sensors.join();
        if (!s.isOk()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "service des actifs indisponible");
        }
        return OverviewAssembler.sensorStates(f, clock.instant(), props.silenceSeconds(), s.value(), latest.join(),
                anomalies.join());
    }

    public Downstream.Series series(String type, Long zoneId, Long sensorId, Instant from, Instant to, int points,
                                    String token) {
        String t = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
        if (!SERIES_TYPES.contains(t)) {
            throw bad("type doit valoir PRESSURE, FLOW ou LEVEL");
        }
        if (points < 1 || points > 500) {
            throw bad("points entre 1 et 500");
        }
        DashboardFilter f = filter(zoneId, null, null, from, to);
        Fetched<Downstream.Series> result = call("telemetry",
                () -> client.series(t, zoneId, sensorId, f.from(), f.to(), points, token));
        if (!result.isOk()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "telemetrie indisponible");
        }
        return result.value();
    }

    private <T> CompletableFuture<Fetched<T>> async(String source, Supplier<T> call) {
        return CompletableFuture.supplyAsync(() -> call(source, call), executor);
    }

    /** Une erreur devient un message court ; le detail reste dans les journaux du service. */
    private static <T> Fetched<T> call(String source, Supplier<T> call) {
        try {
            return Fetched.ok(call.get());
        } catch (RestClientResponseException e) {
            log.warn("Source {} : HTTP {}", source, e.getStatusCode().value());
            return Fetched.failed("HTTP " + e.getStatusCode().value());
        } catch (RuntimeException e) {
            log.warn("Source {} indisponible : {}", source, e.toString());
            return Fetched.failed("indisponible");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
