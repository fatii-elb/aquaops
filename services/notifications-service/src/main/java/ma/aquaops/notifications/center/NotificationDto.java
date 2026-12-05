package ma.aquaops.notifications.center;

import java.time.Instant;

/** Notification telle que l'API la renvoie, avec l'etat de lecture de l'utilisateur courant. */
public record NotificationDto(
    Long id,
    String type,
    String category,
    String severity,
    String title,
    String message,
    String source,
    Integer zoneId,
    Integer incidentId,
    String anomalyId,
    Integer sensorId,
    String incidentStatus,
    String assignedTo,
    String actor,
    Instant occurredAt,
    Instant createdAt,
    boolean read,
    Instant readAt,
    /** Evenement d'origine : seulement dans le detail. */
    String payload) {

    public static NotificationDto of(NotificationEntity n, Instant readAt, boolean withPayload) {
        return new NotificationDto(n.id, n.type, n.category, n.severity, n.title, n.message, n.source, n.zoneId,
            n.incidentId, n.anomalyId, n.sensorId, n.incidentStatus, n.assignedTo, n.actor, n.occurredAt, n.createdAt,
            readAt != null, readAt, withPayload ? n.payload : null);
    }
}
