package ma.aquaops.telemetry.stats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import ma.aquaops.telemetry.TelemetryServiceApplication;
import ma.aquaops.telemetry.readings.Reading;
import ma.aquaops.telemetry.readings.ReadingRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * T-10 : dernieres mesures et series agregees sur un jeu de donnees CONNU (zone 9100, capteurs 9 100 001 a 9 100 003).
 *   S1 pression : 10:00:00 = 2, 10:00:30 = 3, 10:01:10 = 4, 10:02:00 = 5
 *   S2 pression : 10:00:10 = 1
 *   S3 pompe    : 10:00:00 FAULT, 10:01:00 NORMAL
 */
@SpringBootTest(classes = TelemetryServiceApplication.class)
@Transactional
class ReadingStatsTests {

    private static final long ZONE = 9100L;
    private static final long S1 = 9_100_001L;
    private static final long S2 = 9_100_002L;
    private static final long S3 = 9_100_003L;
    private static final Instant T0 = Instant.parse("2020-03-01T10:00:00Z");

    @Autowired ReadingRepository readings;
    @Autowired ReadingStatsRepository stats;
    @Autowired WebApplicationContext wac;

    @BeforeEach
    void jeuDeDonnees() {
        pressure(S1, 0, 2.0);
        pressure(S1, 30, 3.0);
        pressure(S1, 70, 4.0);
        pressure(S1, 120, 5.0);
        pressure(S2, 10, 1.0);
        readings.save(new Reading(S3, ZONE, "PUMP_STATE", null, null, "FAULT", T0));
        readings.save(new Reading(S3, ZONE, "PUMP_STATE", null, null, "NORMAL", T0.plusSeconds(60)));
        readings.flush();
    }

    @Test
    void derniereMesureDeChaqueCapteurDeLaZone() {
        List<LatestReading> latest = stats.latest(ZONE);

        assertEquals(List.of(S1, S2, S3), latest.stream().map(LatestReading::sensorId).toList());
        assertEquals(5.0, latest.get(0).value());
        assertEquals(T0.plusSeconds(120), latest.get(0).measuredAt());
        assertEquals(1.0, latest.get(1).value());
        assertEquals("NORMAL", latest.get(2).pumpState());
        assertNull(latest.get(2).value());
    }

    @Test
    void serieAgregeeParLaBaseAvecPeuDePoints() {
        // 2 points sur 2 minutes : tranches de 60 s ; la mesure de 10:02:00 est exclue (to exclu)
        List<ReadingSeries.Point> points = stats.series("PRESSURE", ZONE, null, T0, T0.plusSeconds(120), 60);

        assertEquals(2, points.size());
        assertEquals(new ReadingSeries.Point(T0, 2.0, 1.0, 3.0, 3), points.get(0));
        assertEquals(new ReadingSeries.Point(T0.plusSeconds(60), 4.0, 4.0, 4.0, 1), points.get(1));

        // Un seul capteur
        List<ReadingSeries.Point> s2 = stats.series("PRESSURE", ZONE, S2, T0, T0.plusSeconds(120), 60);
        assertEquals(List.of(new ReadingSeries.Point(T0, 1.0, 1.0, 1.0, 1)), s2);
    }

    @Test
    void pasCalculePourNePasDepasserLeNombreDePoints() {
        assertEquals(60, ReadingStatsController.stepSeconds(T0, T0.plusSeconds(120), 2));
        assertEquals(1, ReadingStatsController.stepSeconds(T0, T0.plusSeconds(120), 500));
        assertEquals(720, ReadingStatsController.stepSeconds(T0, T0.plusSeconds(86_400), 120));
        assertEquals(26, ReadingStatsController.stepSeconds(T0, T0.plusSeconds(101), 4)); // arrondi au-dessus
    }

    @Test
    void apiValideLesParametres() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(wac).build();
        String url = "/api/telemetry/stats/series";
        mvc.perform(get(url).param("type", "PUMP_STATE").param("from", T0.toString())
                .param("to", T0.plusSeconds(60).toString())).andExpect(status().isBadRequest());
        mvc.perform(get(url).param("type", "PRESSURE").param("from", T0.toString())
                .param("to", T0.toString())).andExpect(status().isBadRequest());
        mvc.perform(get(url).param("type", "PRESSURE").param("from", T0.toString())
                .param("to", T0.plusSeconds(40L * 86_400).toString())).andExpect(status().isBadRequest());
        mvc.perform(get(url).param("type", "PRESSURE").param("from", T0.toString())
                .param("to", T0.plusSeconds(60).toString()).param("points", "0")).andExpect(status().isBadRequest());
        mvc.perform(get(url).param("type", "pressure").param("zoneId", String.valueOf(ZONE))
                        .param("from", T0.toString()).param("to", T0.plusSeconds(120).toString()).param("points", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stepSeconds").value(60))
                .andExpect(jsonPath("$.points.length()").value(2))
                .andExpect(jsonPath("$.points[0].avg").value(2.0));
        mvc.perform(get("/api/telemetry/stats/latest").param("zoneId", String.valueOf(ZONE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
    }

    private void pressure(long sensor, long seconds, double value) {
        readings.save(new Reading(sensor, ZONE, "PRESSURE", value, "bar", null, T0.plusSeconds(seconds)));
    }
}
