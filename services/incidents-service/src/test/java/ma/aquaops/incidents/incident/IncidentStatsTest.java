package ma.aquaops.incidents.incident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import ma.aquaops.incidents.history.IncidentHistoryRecorder;
import ma.aquaops.incidents.state.IncidentStatus;
import org.junit.jupiter.api.Test;

/** T-13 : jeu de reference aux chiffres connus (sert de preuve pour les indicateurs). */
class IncidentStatsTest {

    private static Incident incident(long id, IncidentStatus status, Priority priority, String assignee,
                                     String createdAt) {
        Incident i = new Incident();
        i.setId(id);
        i.setStatus(status);
        i.setPriority(priority);
        i.setAssignee(assignee);
        i.setCreatedAt(Instant.parse(createdAt));
        return i;
    }

    private final List<Incident> dataset = List.of(
            incident(1, IncidentStatus.OPEN, Priority.CRITICAL, null, "2027-01-10T10:00:00Z"),
            incident(2, IncidentStatus.ASSIGNED, Priority.CRITICAL, "Karim", "2027-01-10T11:00:00Z"),
            incident(3, IncidentStatus.IN_PROGRESS, Priority.HIGH, "Karim", "2027-01-10T12:00:00Z"),
            incident(4, IncidentStatus.RESOLVED, Priority.MEDIUM, "Karim", "2027-01-11T08:00:00Z"),
            incident(5, IncidentStatus.CLOSED, Priority.LOW, "Sara", "2027-01-11T08:00:00Z"),
            incident(6, IncidentStatus.OPEN, Priority.LOW, null, "2027-01-12T09:00:00Z"));

    /** 4 resolu en 2 h (7200 s), 5 resolu en 30 min (1800 s) : moyenne 4500 s. */
    private final Map<Long, Instant> resolvedAt = Map.of(
            4L, Instant.parse("2027-01-11T10:00:00Z"),
            5L, Instant.parse("2027-01-11T08:30:00Z"));

    @Test
    void jeuDeReferenceDonneLesChiffresAttendus() {
        IncidentStats s = IncidentStats.compute(dataset, resolvedAt);
        assertThat(s.total()).isEqualTo(6);
        assertThat(s.active()).isEqualTo(4);
        assertThat(s.critical()).isEqualTo(2);
        assertThat(s.unassigned()).isEqualTo(2);
        assertThat(s.resolved()).isEqualTo(2);
        assertThat(s.meanResolutionSeconds()).isEqualTo(4500L);
        assertThat(s.byStatus()).containsEntry(IncidentStatus.OPEN, 2L)
                .containsEntry(IncidentStatus.CONFIRMED, 0L).containsEntry(IncidentStatus.CLOSED, 1L);
        assertThat(s.byPriority()).containsEntry(Priority.CRITICAL, 2L).containsEntry(Priority.LOW, 2L);
    }

    @Test
    void sansIncidentResoluLaMoyenneEstNulle() {
        assertThat(IncidentStats.compute(dataset, Map.of()).meanResolutionSeconds()).isNull();
    }

    @Test
    void listeVideDonneDesZeros() {
        IncidentStats s = IncidentStats.compute(List.of(), Map.of());
        assertThat(s.total()).isZero();
        assertThat(s.active()).isZero();
        assertThat(s.meanResolutionSeconds()).isNull();
        assertThat(s.byStatus()).hasSize(IncidentStatus.values().length);
    }

    @Test
    void laPeriodeFiltreSurLaDateDeCreation() {
        IncidentRepository repository = mock(IncidentRepository.class);
        IncidentHistoryRecorder history = mock(IncidentHistoryRecorder.class);
        when(repository.findAll()).thenReturn(dataset);
        when(history.firstResolvedAtByIncident()).thenReturn(resolvedAt);
        IncidentStatsService service = new IncidentStatsService(repository, history);

        IncidentStats s = service.stats(Instant.parse("2027-01-11T00:00:00Z"), null);
        assertThat(s.total()).isEqualTo(3);
        assertThat(s.active()).isEqualTo(1);
        assertThat(s.resolved()).isEqualTo(2);
        assertThat(s.meanResolutionSeconds()).isEqualTo(4500L);

        IncidentStats none = service.stats(null, Instant.parse("2027-01-01T00:00:00Z"));
        assertThat(none.total()).isZero();
    }
}
