package ma.aquaops.detection.stats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import ma.aquaops.detection.anomaly.AnomalyStatus;
import ma.aquaops.detection.anomaly.AnomalyStore;
import ma.aquaops.detection.anomaly.Severity;
import ma.aquaops.detection.anomaly.StoredAnomaly;
import ma.aquaops.detection.anomaly.StoredAnomalyRepository;
import ma.aquaops.detection.stats.AnomalyDashboardStats.DayCount;
import ma.aquaops.detection.stats.AnomalyDashboardStats.ZoneCount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * T-10 : agregats des anomalies sur un jeu de donnees CONNU (zones 9101 et 9102, mars 2020 : propres a ce test).
 *   zone 9101 : a1 fuite OUVERTE 01/03 08:00, a2 pompe RESOLUE 01/03 09:00, a3 silence OUVERT 02/03 10:00 (capteur 13),
 *               a4 niveau bas RESOLU 02/03 11:00, a5 silence OUVERT 20/02 (hors periode, capteur 15)
 *   zone 9102 : b1 fuite OUVERTE 01/03 10:00
 */
@SpringBootTest
@Transactional
class AnomalyStatsTests {

    private static final Instant FROM = Instant.parse("2020-03-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2020-03-03T00:00:00Z");
    private static final String URL = "/api/detection/anomalies/stats/dashboard";

    @Autowired AnomalyStatsService service;
    @Autowired StoredAnomalyRepository repository;
    @Autowired WebApplicationContext wac;

    @BeforeEach
    void jeuDeDonnees() {
        save("a1", "LEAK_SUSPECTED", 9101, 11, AnomalyStatus.OPEN, "2020-03-01T08:00:00Z");
        save("a2", "PUMP_FAULT", 9101, 12, AnomalyStatus.RESOLVED, "2020-03-01T09:00:00Z");
        save("a3", "SENSOR_SILENT", 9101, 13, AnomalyStatus.OPEN, "2020-03-02T10:00:00Z");
        save("a4", "LOW_LEVEL", 9101, 14, AnomalyStatus.RESOLVED, "2020-03-02T11:00:00Z");
        save("a5", "SENSOR_SILENT", 9101, 15, AnomalyStatus.OPEN, "2020-02-20T12:00:00Z");
        save("b1", "LEAK_SUSPECTED", 9102, 21, AnomalyStatus.OPEN, "2020-03-01T10:00:00Z");
    }

    @Test
    void comptesExactsPourUneZone() {
        AnomalyDashboardStats s = service.compute(new AnomalyStatsFilter(9101, null, null, FROM, TO));

        assertEquals(4, s.total());
        assertEquals(2, s.resolved());
        assertEquals(3, s.open()); // a1, a3 et a5 (a5 hors periode mais toujours ouverte)
        assertEquals(Map.of("LEAK_SUSPECTED", 1L, "LOW_LEVEL", 1L, "PUMP_FAULT", 1L, "SENSOR_SILENT", 1L), s.byType());
        assertEquals(Map.of("LOW", 1L, "MEDIUM", 1L, "HIGH", 1L, "CRITICAL", 1L), s.bySeverity());
        assertEquals(Map.of("OPEN", 2L, "RESOLVED", 2L), s.byStatus());
        assertEquals(List.of(new ZoneCount(9101, 4, 3, 1)), s.byZone());
        assertEquals(List.of(new DayCount(LocalDate.of(2020, 3, 1), 2), new DayCount(LocalDate.of(2020, 3, 2), 2)),
                s.byDay());
        assertEquals(List.of(13, 15), s.silentSensorIds());
    }

    @Test
    void filtresTypeEtGravite() {
        AnomalyDashboardStats fuites = service.compute(new AnomalyStatsFilter(9101, "LEAK_SUSPECTED", null, FROM, TO));
        assertEquals(1, fuites.total());
        assertEquals(1, fuites.open());

        // Toutes zones, periode de mars 2020 : a1 et b1 sont critiques
        AnomalyDashboardStats critiques = service.compute(new AnomalyStatsFilter(null, null, Severity.CRITICAL, FROM, TO));
        assertEquals(2, critiques.total());
        assertEquals(Map.of("LEAK_SUSPECTED", 2L), critiques.byType());
        assertEquals(List.of(new DayCount(LocalDate.of(2020, 3, 1), 2)), critiques.byDay());

        AnomalyDashboardStats moyennes = service.compute(new AnomalyStatsFilter(9101, null, Severity.MEDIUM, FROM, TO));
        assertEquals(1, moyennes.total());
        assertEquals(2, moyennes.open());
    }

    @Test
    void apiSecuriseeEtValidee() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(get(URL).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_visiteur"))))
                .andExpect(status().isForbidden());
        mvc.perform(get(URL).param("severity", "URGENTE")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_operateur"))))
                .andExpect(status().isBadRequest());
        mvc.perform(get(URL).param("zoneId", "9101").param("from", FROM.toString()).param("to", TO.toString())
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_operateur"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.open").value(3))
                .andExpect(jsonPath("$.silentSensorIds[0]").value(13));
    }

    private void save(String id, String type, int zone, int sensor, AnomalyStatus status, String detectedAt) {
        Instant at = Instant.parse(detectedAt);
        StoredAnomaly a = new StoredAnomaly();
        a.anomalyId = "t10-" + id + "-" + zone;
        a.type = type;
        a.zoneId = zone;
        a.sensorId = sensor;
        a.status = status;
        a.dedupKey = AnomalyStore.dedupKey(type, zone, sensor) + ":t10-" + id;
        a.measuredAt = at.minusSeconds(2);
        a.detectedAt = at;
        a.resolvedAt = status == AnomalyStatus.RESOLVED ? at.plusSeconds(60) : null;
        repository.save(a);
    }
}
