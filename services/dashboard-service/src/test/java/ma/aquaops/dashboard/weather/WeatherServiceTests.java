package ma.aquaops.dashboard.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import ma.aquaops.dashboard.config.DashboardProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

/** Meteo Open-Meteo : lecture de la reponse, cache de 10 min, derniere valeur connue en cas de panne. */
class WeatherServiceTests {

    private static final Instant T0 = Instant.parse("2026-12-06T12:00:00Z");
    private static final String URL = "https://meteo.test/v1/forecast?latitude=34.0209&longitude=-6.8416"
            + "&current=temperature_2m,weather_code,wind_speed_10m,is_day&timeformat=unixtime";
    private static final String BODY = """
            {"latitude":34.0,"longitude":-6.8,"current":{"time":1796558400,"interval":900,
             "temperature_2m":22.4,"weather_code":0,"wind_speed_10m":12.3,"is_day":1}}""";

    private final AtomicReference<Instant> now = new AtomicReference<>(T0);
    private MockRestServiceServer server;
    private WeatherService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        Clock clock = new Clock() {
            public ZoneOffset getZone() { return ZoneOffset.UTC; }
            public Clock withZone(java.time.ZoneId z) { return this; }
            public Instant instant() { return now.get(); }
        };
        DashboardProperties.Weather props = new DashboardProperties.Weather(true, "https://meteo.test/v1/forecast",
                "Rabat", 34.0209, -6.8416, 600, 1000, 1000);
        service = new WeatherService(props, builder.build(), clock);
    }

    @Test
    void litLaMeteoEtLaGardeDixMinutes() {
        server.expect(once(), requestTo(URL)).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));

        Weather w = service.current();
        assertEquals("Rabat", w.location());
        assertEquals(22.4, w.temperatureC());
        assertEquals("Ciel dégagé", w.description());
        assertEquals("sunny", w.icon());
        assertEquals(Instant.ofEpochSecond(1796558400), w.observedAt());
        assertFalse(w.stale());

        now.set(T0.plusSeconds(599));
        assertEquals(22.4, service.current().temperatureC()); // pas de second appel
        server.verify();
    }

    @Test
    void renvoieLaDerniereValeurConnueQuandOpenMeteoTombe() {
        server.expect(once(), requestTo(URL)).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(URL)).andRespond(withServerError());
        service.current();

        now.set(T0.plusSeconds(601));
        Weather w = service.current();
        assertTrue(w.stale());
        assertEquals(22.4, w.temperatureC());
        now.set(T0.plusSeconds(630));
        assertTrue(service.current().stale()); // pas de nouvel essai pendant 1 min
        server.verify();
    }

    @Test
    void sansValeurConnueRepond503() {
        server.expect(once(), requestTo(URL)).andRespond(withServerError());
        ResponseStatusException e = assertThrows(ResponseStatusException.class, service::current);
        assertEquals(503, e.getStatusCode().value());
    }

    @Test
    void meteoDesactivee() {
        WeatherService off = new WeatherService(new DashboardProperties.Weather(false, "x", "Rabat", 0, 0, 600, 1, 1),
                RestClient.create(), Clock.systemUTC());
        assertThrows(ResponseStatusException.class, off::current);
    }
}
