package ma.aquaops.notifications.center;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class NotificationFactoryTest {

    private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");
    private final JsonMapper json = JsonMapper.builder().build();

    private NotificationEntity incident(String body) {
        return NotificationFactory.fromIncidentEvent(json.readTree(body), body, NOW).orElseThrow();
    }

    @Test
    void incidentCreeCritique() {
        NotificationEntity n = incident("""
            {"eventVersion":"1","eventType":"INCIDENT_CREATED","incidentId":42,"zoneId":3,"status":"OPEN",
             "priority":"CRITICAL","anomalyId":"a-1","occurredAt":"2026-10-12T21:30:05Z"}""");
        assertThat(n.type).isEqualTo("INCIDENT_CREATED");
        assertThat(n.category).isEqualTo("INCIDENT");
        assertThat(n.severity).isEqualTo("CRITICAL");
        assertThat(n.severityRank).isEqualTo(4);
        assertThat(n.title).isEqualTo("Nouvel incident #42");
        assertThat(n.message).isEqualTo("Incident #42 ouvert dans la zone 3 (priorité critique).");
        assertThat(n.zoneId).isEqualTo(3);
        assertThat(n.anomalyId).isEqualTo("a-1");
        assertThat(n.occurredAt).isEqualTo(Instant.parse("2026-10-12T21:30:05Z"));
        assertThat(n.createdAt).isEqualTo(NOW);
        assertThat(n.source).isEqualTo("incident-events");
        assertThat(n.dedupKey).isEqualTo("incident:42:INCIDENT_CREATED:OPEN:2026-10-12T21:30:05Z");
        assertThat(n.dedupGroup).isNull();
    }

    @Test
    void affectationAvecTechnicienEtActeur() {
        NotificationEntity n = incident("""
            {"eventVersion":"1","eventType":"INCIDENT_ASSIGNED","incidentId":42,"zoneId":3,"status":"ASSIGNED",
             "assignedTo":"tech1","actor":"sup1","occurredAt":"2026-10-12T21:35:00Z"}""");
        assertThat(n.title).isEqualTo("Incident #42 affecté");
        assertThat(n.message).isEqualTo("Incident #42 dans la zone 3 a été affecté à tech1 par sup1.");
        assertThat(n.assignedTo).isEqualTo("tech1");
        assertThat(n.severity).isNull();
        assertThat(n.severityRank).isZero();
    }

    @Test
    void changementEtatLibelleFrancais() {
        NotificationEntity n = incident("""
            {"eventVersion":"1","eventType":"INCIDENT_STATUS_CHANGED","incidentId":7,"zoneId":1,"status":"IN_PROGRESS",
             "occurredAt":"2026-10-12T21:35:00Z"}""");
        assertThat(n.message).isEqualTo("Incident #7 dans la zone 1 est maintenant « En cours ».");
    }

    @Test
    void severityAccepteeQuandPriorityAbsente() {
        NotificationEntity n = incident("""
            {"eventVersion":"1","eventType":"INCIDENT_CREATED","incidentId":1,"zoneId":1,"status":"OPEN",
             "severity":"HIGH","occurredAt":"2026-10-12T21:30:05Z"}""");
        assertThat(n.severity).isEqualTo("HIGH");
    }

    @Test
    void dateIllisibleRemplaceeParMaintenant() {
        NotificationEntity n = incident("""
            {"eventVersion":"1","eventType":"INCIDENT_CLOSED","incidentId":1,"zoneId":1,"status":"CLOSED","occurredAt":"hier"}""");
        assertThat(n.occurredAt).isEqualTo(NOW);
    }

    @Test
    void autreVersionOuChampManquantIgnores() {
        String v2 = "{\"eventVersion\":\"2\",\"eventType\":\"INCIDENT_CREATED\",\"incidentId\":1}";
        String sansId = "{\"eventVersion\":\"1\",\"eventType\":\"INCIDENT_CREATED\"}";
        assertThat(NotificationFactory.fromIncidentEvent(json.readTree(v2), v2, NOW)).isEmpty();
        assertThat(NotificationFactory.fromIncidentEvent(json.readTree(sansId), sansId, NOW)).isEmpty();
    }

    @Test
    void anomalieFuite() {
        String body = """
            {"eventVersion":"1","anomalyId":"7b0f","type":"LEAK_SUSPECTED","zoneId":3,"sensorId":12,
             "dedupKey":"LEAK_SUSPECTED:3:12","severity":"CRITICAL","measuredAt":"2026-10-12T21:30:00Z",
             "detectedAt":"2026-10-12T21:30:04Z"}""";
        NotificationEntity n = NotificationFactory.fromAnomalyEvent(json.readTree(body), body, NOW).orElseThrow();
        assertThat(n.type).isEqualTo("ANOMALY_DETECTED");
        assertThat(n.category).isEqualTo("ANOMALY");
        assertThat(n.title).isEqualTo("Anomalie : fuite probable");
        assertThat(n.message).isEqualTo("Fuite probable détectée dans la zone 3 (capteur 12).");
        assertThat(n.occurredAt).isEqualTo(Instant.parse("2026-10-12T21:30:04Z"));
        assertThat(n.dedupKey).isEqualTo("anomaly:7b0f");
        assertThat(n.dedupGroup).isEqualTo("anomaly:LEAK_SUSPECTED:3:12");
        assertThat(n.payload).isEqualTo(body);
    }

    @Test
    void anomalieSansCleDeDeduplicationGroupeeParTypeZoneCapteur() {
        String body = """
            {"eventVersion":"1","anomalyId":"x","type":"SENSOR_SILENT","zoneId":2,"sensorId":5,
             "measuredAt":"2026-10-12T21:30:00Z","detectedAt":"2026-10-12T21:30:04Z"}""";
        NotificationEntity n = NotificationFactory.fromAnomalyEvent(json.readTree(body), body, NOW).orElseThrow();
        assertThat(n.dedupGroup).isEqualTo("anomaly:SENSOR_SILENT:2:5");
        assertThat(n.severity).isNull();
    }

    @Test
    void criticiteInconnueIgnoree() {
        assertThat(NotificationFactory.severityRank("ENORME")).isZero();
        String body = """
            {"eventVersion":"1","anomalyId":"x","type":"PUMP_FAULT","zoneId":2,"severity":"ENORME","detectedAt":"2026-10-12T21:30:04Z"}""";
        assertThat(NotificationFactory.fromAnomalyEvent(json.readTree(body), body, NOW).orElseThrow().severity).isNull();
    }
}
