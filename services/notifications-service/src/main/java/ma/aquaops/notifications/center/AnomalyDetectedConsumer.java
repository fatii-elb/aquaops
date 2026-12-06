package ma.aquaops.notifications.center;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consomme anomaly-detected (contrat v1) : chaque anomalie nouvelle devient une notification.
 * Un message illisible ou d'une autre version est journalise puis acquitte, pour ne pas bloquer la partition.
 */
@Component
public class AnomalyDetectedConsumer {

    private static final Logger log = LoggerFactory.getLogger(AnomalyDetectedConsumer.class);

    private final JsonMapper jsonMapper;
    private final NotificationCenterService center;

    public AnomalyDetectedConsumer(JsonMapper jsonMapper, NotificationCenterService center) {
        this.jsonMapper = jsonMapper;
        this.center = center;
    }

    @KafkaListener(topics = "${aquaops.notifications.anomaly-topic:anomaly-detected}", groupId = "notifications-service")
    public void handle(String message, Acknowledgment ack) {
        try {
            var node = jsonMapper.readTree(message);
            var notification = NotificationFactory.fromAnomalyEvent(node, message, Instant.now());
            if (notification.isEmpty()) {
                log.warn("Evenement anomaly-detected ignore (version inconnue ou champs obligatoires absents)");
            } else {
                center.ingest(notification.get());
            }
            ack.acknowledge();
        } catch (JacksonException e) {
            log.warn("Evenement anomaly-detected illisible ignore : {}", e.getOriginalMessage());
            ack.acknowledge();
        }
        // Toute autre erreur (base indisponible...) remonte : le message n'est pas acquitte et sera relu.
    }
}
