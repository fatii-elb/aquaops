package ma.aquaops.incidents.stats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import ma.aquaops.incidents.stats.IncidentDashboardStats.DayCount;
import ma.aquaops.incidents.stats.IncidentDashboardStats.ZoneCount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;

/**
 * T-10 : agregats du Dashboard sur un jeu de donnees CONNU, contre PostgreSQL (comme les autres tests du service).
 * Les incidents sont places dans une zone tiree au hasard : les donnees deja presentes en base ne comptent pas.
 * Chaque test est annule a la fin (@Transactional).
 *
 * Jeu de donnees (zone Z, periode du 1er au 3 mars 2020) :
 *   A  LEAK_SUSPECTED CRITICAL OPEN         non affecte   01/03 08:00
 *   B  PUMP_FAULT     HIGH     ASSIGNED     tech1         01/03 09:00
 *   C  LEAK_SUSPECTED CRITICAL RESOLVED                   02/03 10:00  resolu 10:30 (puis encore 11:00)
 *   D  LOW_LEVEL      LOW      CLOSED                     02/03 12:00  resolu 13:30
 *   E  SENSOR_SILENT  MEDIUM   IN_PROGRESS  non affecte   20/02 (hors periode)
 */
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "spring.kafka.bootstrap-servers=127.0.0.1:1"
})
@Transactional
class IncidentStatsRepositoryTests {

    private static final Instant FROM = Instant.parse("2020-03-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2020-03-03T00:00:00Z");

    @Autowired
    IncidentStatsRepository repository;

    @Autowired
    IncidentDashboardStatsController controller;

    @Autowired
    JdbcTemplate jdbc;

    long zone;

    @BeforeEach
    void jeuDeDonnees() {
        zone = ThreadLocalRandom.current().nextLong(1_000_000_000L, 2_000_000_000L);
        insert("LEAK_SUSPECTED", "CRITICAL", "OPEN", null, "2020-03-01T08:00:00Z");
        insert("PUMP_FAULT", "HIGH", "ASSIGNED", "tech1", "2020-03-01T09:00:00Z");
        long c = insert("LEAK_SUSPECTED", "CRITICAL", "RESOLVED", "tech1", "2020-03-02T10:00:00Z");
        resolved(c, "2020-03-02T10:30:00Z");
        resolved(c, "2020-03-02T11:00:00Z");
        long d = insert("LOW_LEVEL", "LOW", "CLOSED", "tech2", "2020-03-02T12:00:00Z");
        resolved(d, "2020-03-02T13:30:00Z");
        insert("SENSOR_SILENT", "MEDIUM", "IN_PROGRESS", " ", "2020-02-20T12:00:00Z");
    }

    @Test
    void comptesEtTempsMoyenExactsSurLaPeriode() {
        IncidentDashboardStats s = repository.compute(new IncidentStatsFilter(zone, null, null, FROM, TO));

        assertEquals(4, s.total());
        assertEquals(2, s.resolved());
        assertEquals(1L, s.byStatus().get("OPEN"));
        assertEquals(1L, s.byStatus().get("ASSIGNED"));
        assertEquals(1L, s.byStatus().get("RESOLVED"));
        assertEquals(1L, s.byStatus().get("CLOSED"));
        assertEquals(0L, s.byStatus().get("IN_PROGRESS"));
        assertEquals(2L, s.byPriority().get("CRITICAL"));
        assertEquals(1L, s.byPriority().get("HIGH"));
        assertEquals(0L, s.byPriority().get("MEDIUM"));
        assertEquals(1L, s.byPriority().get("LOW"));
        // (1800 s + 5400 s) / 2 : premier passage a RESOLVED seulement
        assertEquals(3600L, s.meanResolutionSeconds());
        assertEquals(List.of(new DayCount(LocalDate.of(2020, 3, 1), 2), new DayCount(LocalDate.of(2020, 3, 2), 2)),
                s.byDay());
        assertEquals(List.of(4, 3, 2, 1), s.recent().stream().map(r -> order(r.createdAt())).toList());
    }

    @Test
    void etatCourantIgnoreLaPeriode() {
        IncidentDashboardStats s = repository.compute(new IncidentStatsFilter(zone, null, null, FROM, TO));

        assertEquals(3, s.open());          // A, B et E (E est hors periode mais toujours actif)
        assertEquals(1, s.openCritical());  // A
        assertEquals(2, s.unassigned());    // A et E (affectation vide)
        assertEquals(List.of(new ZoneCount(zone, 4, 3, 1)), s.byZone());
    }

    @Test
    void filtresTypeEtPriorite() {
        IncidentDashboardStats fuite = repository.compute(new IncidentStatsFilter(zone, "LEAK_SUSPECTED", null, FROM, TO));
        assertEquals(2, fuite.total());
        assertEquals(1, fuite.open());
        assertEquals(1800L, fuite.meanResolutionSeconds());

        IncidentDashboardStats basse = repository.compute(new IncidentStatsFilter(zone, null, "LOW", FROM, TO));
        assertEquals(1, basse.total());
        assertEquals(0, basse.open());
        assertEquals(5400L, basse.meanResolutionSeconds());
    }

    @Test
    void aucunIncidentDonneDesZerosEtUnTempsMoyenNul() {
        IncidentDashboardStats s = repository.compute(new IncidentStatsFilter(zone + 1, null, null, FROM, TO));
        assertEquals(0, s.total());
        assertEquals(0, s.open());
        assertNull(s.meanResolutionSeconds());
        assertEquals(List.of(), s.byZone());
        assertEquals(List.of(), s.recent());
    }

    @Test
    void parametresInvalidesRenvoient400() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
        mvc.perform(get("/api/incidents/stats/dashboard").param("priority", "URGENT"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/incidents/stats/dashboard")
                        .param("from", "2020-03-03T00:00:00Z").param("to", "2020-03-01T00:00:00Z"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/incidents/stats/dashboard").param("zoneId", String.valueOf(zone))
                        .param("from", FROM.toString()).param("to", TO.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.meanResolutionSeconds").value(3600));
    }

    /** Rang de creation (A=1 ... D=4) d'apres l'heure : sert a verifier l'ordre « plus recent d'abord ». */
    private static int order(Instant createdAt) {
        return switch (createdAt.toString()) {
            case "2020-03-01T08:00:00Z" -> 1;
            case "2020-03-01T09:00:00Z" -> 2;
            case "2020-03-02T10:00:00Z" -> 3;
            case "2020-03-02T12:00:00Z" -> 4;
            default -> -1;
        };
    }

    private long insert(String type, String priority, String status, String assignee, String createdAt) {
        Timestamp at = Timestamp.from(Instant.parse(createdAt));
        return jdbc.queryForObject(
                "INSERT INTO incidents (zone_id, type, priority, status, assignee, created_at, updated_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class, zone, type, priority, status, assignee, at, at);
    }

    private void resolved(long incidentId, String at) {
        jdbc.update("INSERT INTO incident_history (incident_id, action, from_status, to_status, author, occurred_at)"
                        + " VALUES (?, 'STATUS_CHANGED', 'IN_PROGRESS', 'RESOLVED', 'tech1', ?)",
                incidentId, Timestamp.from(Instant.parse(at)));
    }
}
