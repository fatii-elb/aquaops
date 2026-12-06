package ma.aquaops.dashboard.client;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import ma.aquaops.dashboard.config.DashboardProperties;
import ma.aquaops.dashboard.config.HttpClientsConfig;
import ma.aquaops.dashboard.service.DashboardFilter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;

/**
 * Lecture des API existantes et des paquets « stats » (T-10). Chaque appel transmet le jeton de l'utilisateur :
 * les services qui verifient les roles (actifs, detection) appliquent leurs propres droits.
 */
@Component
public class DownstreamClient {

    private final RestClient incidents;
    private final RestClient detection;
    private final RestClient telemetry;
    private final RestClient assets;

    public DownstreamClient(@Qualifier(HttpClientsConfig.DOWNSTREAM) RestClient.Builder builder,
                            DashboardProperties props) {
        DashboardProperties.Services s = props.services();
        this.incidents = builder.clone().baseUrl(s.incidentsUrl()).build();
        this.detection = builder.clone().baseUrl(s.detectionUrl()).build();
        this.telemetry = builder.clone().baseUrl(s.telemetryUrl()).build();
        this.assets = builder.clone().baseUrl(s.assetsUrl()).build();
    }

    public List<Downstream.Zone> zones(String token) {
        return get(assets, token, u -> u.path("/api/assets/zones").build(),
                new ParameterizedTypeReference<List<Downstream.Zone>>() { });
    }

    public List<Downstream.Sensor> sensors(String token) {
        return get(assets, token, u -> u.path("/api/assets/sensors").build(),
                new ParameterizedTypeReference<List<Downstream.Sensor>>() { });
    }

    public List<Downstream.Tank> tanks(String token) {
        return get(assets, token, u -> u.path("/api/assets/tanks").build(),
                new ParameterizedTypeReference<List<Downstream.Tank>>() { });
    }

    public Downstream.IncidentStats incidentStats(DashboardFilter f, String token) {
        return get(incidents, token, u -> u.path("/api/incidents/stats/dashboard")
                        .queryParamIfPresent("zoneId", Optional.ofNullable(f.zoneId()))
                        .queryParamIfPresent("type", Optional.ofNullable(f.type()))
                        .queryParamIfPresent("priority", Optional.ofNullable(f.severity()))
                        .queryParam("from", f.from())
                        .queryParam("to", f.to())
                        .build(),
                new ParameterizedTypeReference<Downstream.IncidentStats>() { });
    }

    public Downstream.AnomalyStats anomalyStats(DashboardFilter f, String token) {
        return get(detection, token, u -> u.path("/api/detection/anomalies/stats/dashboard")
                        .queryParamIfPresent("zoneId", Optional.ofNullable(f.zoneId()))
                        .queryParamIfPresent("type", Optional.ofNullable(f.type()))
                        .queryParamIfPresent("severity", Optional.ofNullable(f.severity()))
                        .queryParam("from", f.from())
                        .queryParam("to", f.to())
                        .build(),
                new ParameterizedTypeReference<Downstream.AnomalyStats>() { });
    }

    public List<Downstream.LatestReading> latestReadings(Long zoneId, String token) {
        return get(telemetry, token, u -> u.path("/api/telemetry/stats/latest")
                        .queryParamIfPresent("zoneId", Optional.ofNullable(zoneId))
                        .build(),
                new ParameterizedTypeReference<List<Downstream.LatestReading>>() { });
    }

    public Downstream.Series series(String type, Long zoneId, Long sensorId, Instant from, Instant to, int points,
                                    String token) {
        return get(telemetry, token, u -> u.path("/api/telemetry/stats/series")
                        .queryParam("type", type)
                        .queryParamIfPresent("zoneId", Optional.ofNullable(zoneId))
                        .queryParamIfPresent("sensorId", Optional.ofNullable(sensorId))
                        .queryParam("from", from)
                        .queryParam("to", to)
                        .queryParam("points", points)
                        .build(),
                new ParameterizedTypeReference<Downstream.Series>() { });
    }

    private static <T> T get(RestClient client, String token, Function<UriBuilder, java.net.URI> uri,
                             ParameterizedTypeReference<T> type) {
        return client.get()
                .uri(uri)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .body(type);
    }
}
