package ma.aquaops.notifications.center;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** De bout en bout dans le service : Kafka -> notification persistee, dedupliquee ; e-mail FR-22 une seule fois. */
@SpringBootTest(properties = {"spring.kafka.consumer.auto-offset-reset=earliest", "aquaops.notifications.missions.enabled=true"})
@EmbeddedKafka(partitions = 1, topics = {"incident-events", "anomaly-detected", "intervention-events"}, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@DirtiesContext
class NotificationKafkaIntegrationTest {

    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired KafkaListenerEndpointRegistry registry;
    @Autowired NotificationRepository repository;
    @MockitoBean JavaMailSender mailSender;

    @BeforeEach
    void waitForConsumers() {
        for (MessageListenerContainer container : registry.getListenerContainers()) {
            ContainerTestUtils.waitForAssignment(container, 1);
        }
    }

    @Test
    void incidentCritiqueRejoueUneSeuleNotificationEtUnSeulEmail() {
        String event = """
            {"eventVersion":"1","eventType":"INCIDENT_CREATED","incidentId":7001,"zoneId":3,"status":"OPEN",
             "priority":"CRITICAL","occurredAt":"2026-12-05T10:00:00Z"}""";
        kafka.send("incident-events", event);
        kafka.send("incident-events", event);
        kafka.send("incident-events", "pas du json");

        await().atMost(Duration.ofSeconds(30)).until(() -> repository.findAll().stream().anyMatch(n -> Integer.valueOf(7001).equals(n.incidentId)));
        // laisse le temps au doublon d'etre traite
        await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).until(() -> true);
        assertThat(repository.findAll().stream().filter(n -> Integer.valueOf(7001).equals(n.incidentId)).count()).isEqualTo(1);
        verify(mailSender, timeout(5000).times(1)).send(any(SimpleMailMessage.class));
    }

    @Test
    void anomalieDetecteeDevientUneNotification() {
        kafka.send("anomaly-detected", """
            {"eventVersion":"1","anomalyId":"k-1","type":"PUMP_FAULT","zoneId":4,"sensorId":9,"severity":"HIGH",
             "measuredAt":"2026-12-05T10:00:00Z","detectedAt":"2026-12-05T10:00:02Z"}""");
        kafka.send("anomaly-detected", "{\"eventVersion\":\"9\"}");

        await().atMost(Duration.ofSeconds(30)).until(() -> repository.findAll().stream().anyMatch(n -> "k-1".equals(n.anomalyId)));
        NotificationEntity n = repository.findAll().stream().filter(x -> "k-1".equals(x.anomalyId)).findFirst().orElseThrow();
        assertThat(n.title).isEqualTo("Anomalie : pompe en défaut");
        assertThat(n.severity).isEqualTo("HIGH");
        assertThat(n.zoneId).isEqualTo(4);
    }
}
