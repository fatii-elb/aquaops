package ma.aquaops.notifications.center;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;

/** Deduplication par cle et par fenetre, reprise du technicien assigne. */
@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false", "aquaops.notifications.dedup-window=PT10M"})
class NotificationIngestTests {

    private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

    @Autowired NotificationCenterService service;
    @Autowired NotificationRepository repository;
    @MockitoBean JavaMailSender mailSender;
    private final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    private NotificationEntity incident(String body) {
        return NotificationFactory.fromIncidentEvent(json.readTree(body), body, NOW).orElseThrow();
    }

    private NotificationEntity anomaly(String id, String detectedAt) {
        String body = """
            {"eventVersion":"1","anomalyId":"%s","type":"LEAK_SUSPECTED","zoneId":3,"sensorId":12,
             "dedupKey":"LEAK_SUSPECTED:3:12","severity":"CRITICAL","detectedAt":"%s"}""".formatted(id, detectedAt);
        return NotificationFactory.fromAnomalyEvent(json.readTree(body), body, NOW).orElseThrow();
    }

    @Test
    void unMemeEvenementRejoueNestEnregistreQuUneFois() {
        String body = """
            {"eventVersion":"1","eventType":"INCIDENT_CREATED","incidentId":42,"zoneId":3,"status":"OPEN","occurredAt":"2026-10-12T21:30:05Z"}""";
        assertThat(service.ingest(incident(body))).isPresent();
        for (int i = 0; i < 99; i++) {
            assertThat(service.ingest(incident(body))).isEmpty();
        }
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    void anomaliePersistanteDansLaFenetreUneSeuleNotification() {
        assertThat(service.ingest(anomaly("a1", "2026-12-05T10:00:00Z"))).isPresent();
        assertThat(service.ingest(anomaly("a1", "2026-12-05T10:00:00Z"))).isEmpty();
        // nouvel identifiant, meme cle, 5 min plus tard : dans la fenetre
        assertThat(service.ingest(anomaly("a2", "2026-12-05T10:05:00Z"))).isEmpty();
        // 11 min apres la premiere : hors fenetre
        assertThat(service.ingest(anomaly("a3", "2026-12-05T10:11:00Z"))).isPresent();
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    void leTechnicienAssigneEstReprisSurLesEvenementsSuivants() {
        service.ingest(incident("""
            {"eventVersion":"1","eventType":"INCIDENT_ASSIGNED","incidentId":7,"zoneId":1,"status":"ASSIGNED","assignedTo":"tech1","occurredAt":"2026-10-12T21:35:00Z"}"""));
        NotificationEntity resolved = service.ingest(incident("""
            {"eventVersion":"1","eventType":"INCIDENT_RESOLVED","incidentId":7,"zoneId":1,"status":"RESOLVED","occurredAt":"2026-10-12T22:00:00Z"}""")).orElseThrow();
        assertThat(resolved.assignedTo).isEqualTo("tech1");
    }
}
