package ma.aquaops.incidents.incident;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import ma.aquaops.incidents.state.IncidentStatus;
import org.junit.jupiter.api.Test;

class IncidentFilterTest {

    static Incident incident(long id, IncidentStatus status, Priority priority, long zoneId,
                             String assignee, String createdAt, String type, String description) {
        Incident i = new Incident();
        i.setId(id);
        i.setStatus(status);
        i.setPriority(priority);
        i.setZoneId(zoneId);
        i.setAssignee(assignee);
        i.setType(type);
        i.setDescription(description);
        i.setCreatedAt(Instant.parse(createdAt));
        i.setUpdatedAt(Instant.parse(createdAt));
        return i;
    }

    private final Incident leak = incident(1, IncidentStatus.OPEN, Priority.CRITICAL, 2, null,
            "2027-01-10T10:00:00Z", "LEAK", "Fuite detectee zone 2");
    private final Incident pump = incident(2, IncidentStatus.ASSIGNED, Priority.HIGH, 3, "Karim",
            "2027-01-12T08:00:00Z", "PUMP_FAULT", "Pompe en panne");

    @Test
    void sansCritereToutPasse() {
        assertThat(IncidentFilter.none().matches(leak)).isTrue();
        assertThat(IncidentFilter.none().matches(pump)).isTrue();
    }

    @Test
    void statutPrioriteEtZone() {
        assertThat(new IncidentFilter(IncidentStatus.OPEN, null, null, null, null, null, null, null).matches(leak)).isTrue();
        assertThat(new IncidentFilter(IncidentStatus.OPEN, null, null, null, null, null, null, null).matches(pump)).isFalse();
        assertThat(new IncidentFilter(null, Priority.HIGH, null, null, null, null, null, null).matches(pump)).isTrue();
        assertThat(new IncidentFilter(null, null, 2L, null, null, null, null, null).matches(pump)).isFalse();
    }

    @Test
    void nonAssigneEtAssigneSansTenirCompteDeLaCasse() {
        assertThat(new IncidentFilter(null, null, null, null, true, null, null, null).matches(leak)).isTrue();
        assertThat(new IncidentFilter(null, null, null, null, true, null, null, null).matches(pump)).isFalse();
        assertThat(new IncidentFilter(null, null, null, null, false, null, null, null).matches(pump)).isTrue();
        assertThat(new IncidentFilter(null, null, null, "karim", null, null, null, null).matches(pump)).isTrue();
        assertThat(new IncidentFilter(null, null, null, "karim", null, null, null, null).matches(leak)).isFalse();
    }

    @Test
    void periodeAvecBornesIncluses() {
        Instant d = Instant.parse("2027-01-10T10:00:00Z");
        assertThat(new IncidentFilter(null, null, null, null, null, d, d, null).matches(leak)).isTrue();
        assertThat(new IncidentFilter(null, null, null, null, null, d.plusSeconds(1), null, null).matches(leak)).isFalse();
        assertThat(new IncidentFilter(null, null, null, null, null, null, d.minusSeconds(1), null).matches(leak)).isFalse();
    }

    @Test
    void rechercheTexteSurTypeDescriptionEtId() {
        assertThat(new IncidentFilter(null, null, null, null, null, null, null, "FUITE").matches(leak)).isTrue();
        assertThat(new IncidentFilter(null, null, null, null, null, null, null, "pump_fault").matches(pump)).isTrue();
        assertThat(new IncidentFilter(null, null, null, null, null, null, null, "pompe").matches(leak)).isFalse();
    }
}
