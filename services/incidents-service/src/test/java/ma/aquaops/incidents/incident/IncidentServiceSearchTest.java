package ma.aquaops.incidents.incident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import ma.aquaops.incidents.history.IncidentHistoryRecorder;
import ma.aquaops.incidents.kafka.IncidentEventPublisher;
import ma.aquaops.incidents.state.IncidentStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** T-13 : filtres, tri et pagination de la liste des incidents. */
class IncidentServiceSearchTest {

    private IncidentService service;

    @BeforeEach
    void setUp() {
        IncidentRepository repository = mock(IncidentRepository.class);
        when(repository.findAll()).thenReturn(List.of(
                IncidentFilterTest.incident(1, IncidentStatus.OPEN, Priority.LOW, 1, null, "2027-01-01T00:00:00Z", "A", "a"),
                IncidentFilterTest.incident(2, IncidentStatus.OPEN, Priority.CRITICAL, 1, null, "2027-01-02T00:00:00Z", "B", "b"),
                IncidentFilterTest.incident(3, IncidentStatus.CLOSED, Priority.HIGH, 2, "Karim", "2027-01-03T00:00:00Z", "C", "c"),
                IncidentFilterTest.incident(4, IncidentStatus.OPEN, Priority.MEDIUM, 2, null, "2027-01-04T00:00:00Z", "D", "d"),
                IncidentFilterTest.incident(5, IncidentStatus.OPEN, Priority.HIGH, 1, null, "2027-01-05T00:00:00Z", "E", "e")));
        service = new IncidentService(repository, mock(IncidentEventPublisher.class), mock(IncidentHistoryRecorder.class));
    }

    private static List<Long> ids(IncidentService.IncidentPage page) {
        return page.items().stream().map(Incident::getId).toList();
    }

    @Test
    void ordreParDefautDuPlusRecentAuPlusAncien() {
        var page = service.search(IncidentFilter.none(), null, null, null, null);
        assertThat(ids(page)).containsExactly(5L, 4L, 3L, 2L, 1L);
        assertThat(page.total()).isEqualTo(5);
    }

    @Test
    void triParPrioriteCroissante() {
        var page = service.search(IncidentFilter.none(), "priority", "asc", null, null);
        assertThat(ids(page)).containsExactly(1L, 4L, 5L, 3L, 2L);
    }

    @Test
    void paginationEtTotalApresFiltres() {
        var filter = new IncidentFilter(IncidentStatus.OPEN, null, null, null, null, null, null, null);
        var page = service.search(filter, "createdAt", "desc", 1, 2);
        assertThat(ids(page)).containsExactly(2L, 1L);
        assertThat(page.total()).isEqualTo(4);
    }

    @Test
    void pageAuDelaDuTotalRenvoieUneListeVide() {
        var page = service.search(IncidentFilter.none(), null, null, 9, 2);
        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isEqualTo(5);
    }

    @Test
    void parametresInvalidesSontRefuses() {
        assertThatThrownBy(() -> service.search(IncidentFilter.none(), "inconnu", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search(IncidentFilter.none(), null, "haut", null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search(IncidentFilter.none(), null, null, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search(IncidentFilter.none(), null, null, 0, 201))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search(IncidentFilter.none(), null, null, -1, 10))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
