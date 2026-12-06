package ma.aquaops.dashboard.weather;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import ma.aquaops.dashboard.config.DashboardProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Meteo actuelle de la ville du reseau (Open-Meteo, gratuit et sans cle).
 * Cache : une reponse est reutilisee pendant cacheSeconds (10 min par defaut), donc l'actualisation du tableau de
 * bord (5 s) n'appelle pas Open-Meteo a chaque fois. Si Open-Meteo ne repond pas, la derniere valeur connue est
 * renvoyee avec stale=true ; sans valeur connue, 503. Apres un echec, pas de nouvel essai pendant 1 min.
 */
@Service
public class WeatherService {

    private static final Logger log = LoggerFactory.getLogger(WeatherService.class);
    private static final Duration RETRY_AFTER_FAILURE = Duration.ofMinutes(1);

    private final DashboardProperties.Weather props;
    private final RestClient http;
    private final Clock clock;

    private Weather cached;
    private Instant lastFailure;

    @Autowired
    public WeatherService(DashboardProperties props, Clock clock) {
        this(props.weather(), defaultClient(props.weather()), clock);
    }

    WeatherService(DashboardProperties.Weather props, RestClient http, Clock clock) {
        this.props = props;
        this.http = http;
        this.clock = clock;
    }

    public synchronized Weather current() {
        if (!props.enabled()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "meteo desactivee");
        }
        Instant now = clock.instant();
        if (cached != null && cached.fetchedAt().plusSeconds(props.cacheSeconds()).isAfter(now)) {
            return cached;
        }
        if (lastFailure != null && lastFailure.plus(RETRY_AFTER_FAILURE).isAfter(now)) {
            return fallback();
        }
        try {
            cached = fetch(now);
            lastFailure = null;
            return cached;
        } catch (RuntimeException e) {
            log.warn("Open-Meteo indisponible : {}", e.toString());
            lastFailure = now;
            return fallback();
        }
    }

    private Weather fallback() {
        if (cached == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "meteo indisponible");
        }
        return new Weather(cached.location(), cached.temperatureC(), cached.weatherCode(), cached.description(),
                cached.icon(), cached.windKmh(), cached.day(), cached.observedAt(), cached.fetchedAt(), true);
    }

    private Weather fetch(Instant now) {
        URI uri = UriComponentsBuilder.fromUriString(props.url())
                .queryParam("latitude", props.latitude())
                .queryParam("longitude", props.longitude())
                .queryParam("current", "temperature_2m,weather_code,wind_speed_10m,is_day")
                .queryParam("timeformat", "unixtime")
                .build().toUri();
        OpenMeteoResponse body = http.get().uri(uri).retrieve().body(OpenMeteoResponse.class);
        if (body == null || body.current() == null || body.current().temperature_2m() == null) {
            throw new IllegalStateException("reponse Open-Meteo sans donnees actuelles");
        }
        OpenMeteoResponse.Current c = body.current();
        Boolean day = c.is_day() == null ? null : c.is_day() == 1;
        String[] d = Weather.describe(c.weather_code(), day);
        return new Weather(props.location(), c.temperature_2m(), c.weather_code(), d[0], d[1], c.wind_speed_10m(),
                day, c.time() == null ? null : Instant.ofEpochSecond(c.time()), now, false);
    }

    private static RestClient defaultClient(DashboardProperties.Weather props) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(props.connectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(props.readTimeoutMs()));
        return RestClient.builder().requestFactory(factory).build();
    }

    /** Champs utiles de la reponse Open-Meteo (/v1/forecast?current=...&timeformat=unixtime). */
    record OpenMeteoResponse(Current current) {
        record Current(Long time, Double temperature_2m, Integer weather_code, Double wind_speed_10m,
                       Integer is_day) {
        }
    }
}
