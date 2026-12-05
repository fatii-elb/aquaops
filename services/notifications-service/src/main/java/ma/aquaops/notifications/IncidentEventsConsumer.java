package ma.aquaops.notifications;

import ma.aquaops.notifications.center.NotificationCenterService;
import ma.aquaops.notifications.center.NotificationFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

@Component
public class IncidentEventsConsumer {

    private final NotificationController notificationController;
    private final AuditLogRepository auditLogRepository;
    private final JsonMapper jsonMapper;
    private final EmailService emailService;
    private final NotificationCenterService center;

    public IncidentEventsConsumer(NotificationController notificationController, AuditLogRepository auditLogRepository, JsonMapper jsonMapper,
            EmailService emailService, NotificationCenterService center) {
        this.notificationController = notificationController;
        this.auditLogRepository = auditLogRepository;
        this.jsonMapper = jsonMapper;
        this.emailService = emailService;
        this.center = center;
    }

    @KafkaListener(topics = "incident-events", groupId = "notifications-service")
    public void handle(String message, Acknowledgment ack) {
        try {
            var node = jsonMapper.readTree(message);

            var eventVersion = node.path("eventVersion").asString("");
            if (!"1".equals(eventVersion)) {
                System.out.println("Version d'événement inconnue ignorée : " + eventVersion);
                ack.acknowledge();
                return;
            }

            var eventType = node.path("eventType").asString("");
            var incidentId = node.path("incidentId").asInt(0);
            var zoneId = node.path("zoneId").asInt(0);
            var occurredAtStr = node.path("occurredAt").asString("");

            Instant occurredAt;
            try {
                occurredAt = Instant.parse(occurredAtStr);
            } catch (Exception e) {
                occurredAt = Instant.now();
            }

            // T-11 : notification persistee, dedupliquee et poussee aux clients du flux temps reel
            var stored = NotificationFactory.fromIncidentEvent(node, message, Instant.now()).flatMap(center::ingest);

            String notification = "Événement: " + eventType + " - Incident " + incidentId + " (Zone " + zoneId + ")";
            notificationController.sendNotification(notification);
            System.out.println("Notification envoyée: " + notification);

            // FR-22 : e-mail si l'incident est critique. Le contrat v1 porte « priority » (« severity » accepte aussi).
            // Seulement pour un evenement nouveau : un rejeu Kafka ne renvoie pas l'e-mail.
            var priority = node.path("priority").asString(node.path("severity").asString(""));
            if ("CRITICAL".equals(priority) && "INCIDENT_CREATED".equals(eventType) && stored.isPresent()) {
                emailService.sendCriticalIncidentEmail(incidentId, zoneId);
            }

            String what = eventType + " sur l'incident " + incidentId + " (zone " + zoneId + ")";
            AuditLog auditLog = new AuditLog("system", occurredAt, what);
            auditLogRepository.save(auditLog);
            System.out.println("Audit enregistré: " + what);

            ack.acknowledge();

        } catch (Exception e) {
            System.err.println("Erreur lors du traitement du message : " + e.getMessage());
            e.printStackTrace();
        }
    }
}
