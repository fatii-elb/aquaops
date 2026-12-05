package ma.aquaops.detection.anomaly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/** T-14 : fiche detaillee (regle, version, preuves) et statistiques des anomalies. */
class AnomalyDetailControllerTest {

    private StoredAnomalyRepository repository;
    private AnomalyDetailController controller;

    @BeforeEach
    void setUp() {
        repository = mock(StoredAnomalyRepository.class);
        controller = new AnomalyDetailController(repository, JsonMapper.builder().build());
    }

    private static StoredAnomaly stored(String id, String type, AnomalyStatus status, String evidenceJson) {
        StoredAnomaly a = new StoredAnomaly();
        a.anomalyId = id;
        a.type = type;
        a.zoneId = 3;
        a.sensorId = 12;
        a.ruleId = "c0a80123-4567-489a-8abc-1234567890ab";
        a.ruleVersion = 2;
        a.status = status;
        a.evidenceJson = evidenceJson;
        a.measuredAt = Instant.parse("2027-01-10T10:00:00Z");
        a.detectedAt = Instant.parse("2027-01-10T10:00:04Z");
        return a;
    }

    @Test
    void laFicheContientLaRegleLaVersionEtLesPreuves() {
        when(repository.findByAnomalyId("a1")).thenReturn(
                Optional.of(stored("a1", "LEAK_SUSPECTED", AnomalyStatus.OPEN, "{\"pressure\":1.1,\"flow\":48.0}")));
        var view = controller.detail("a1");
        assertThat(view.id()).isEqualTo("a1");
        assertThat(view.severity()).isEqualTo("CRITICAL");
        assertThat(view.status()).isEqualTo("OPEN");
        assertThat(view.ruleId()).isEqualTo("c0a80123-4567-489a-8abc-1234567890ab");
        assertThat(view.ruleVersion()).isEqualTo(2);
        assertThat(view.evidence()).containsKeys("pressure", "flow");
    }

    @Test
    void despreuvesAbsentesOuIllisiblesDonnentUneListeVide() {
        when(repository.findByAnomalyId("a2")).thenReturn(
                Optional.of(stored("a2", "PUMP_FAULT", AnomalyStatus.OPEN, "pas du json {")));
        when(repository.findByAnomalyId("a3")).thenReturn(
                Optional.of(stored("a3", "LOW_LEVEL", AnomalyStatus.RESOLVED, null)));
        assertThat(controller.detail("a2").evidence()).isEmpty();
        assertThat(controller.detail("a3").evidence()).isEmpty();
    }

    @Test
    void uneAnomalieInconnueDonne404() {
        when(repository.findByAnomalyId("zzz")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> controller.detail("zzz"))
                .isInstanceOf(ResponseStatusException.class)
                .hasFieldOrPropertyWithValue("statusCode", HttpStatus.NOT_FOUND);
    }

    @Test
    void lesStatistiquesCompterOuvertesResoluesParTypeEtParGravite() {
        when(repository.findByStatus(AnomalyStatus.OPEN)).thenReturn(List.of(
                stored("o1", "LEAK_SUSPECTED", AnomalyStatus.OPEN, null),
                stored("o2", "LEAK_SUSPECTED", AnomalyStatus.OPEN, null),
                stored("o3", "PUMP_FAULT", AnomalyStatus.OPEN, null)));
        when(repository.countByStatus(AnomalyStatus.RESOLVED)).thenReturn(4L);
        var stats = controller.stats();
        assertThat(stats.open()).isEqualTo(3);
        assertThat(stats.resolved()).isEqualTo(4);
        assertThat(stats.total()).isEqualTo(7);
        assertThat(stats.openByType()).containsEntry("LEAK_SUSPECTED", 2L).containsEntry("PUMP_FAULT", 1L);
        assertThat(stats.openBySeverity()).containsEntry("CRITICAL", 2L).containsEntry("HIGH", 1L);
    }
}
