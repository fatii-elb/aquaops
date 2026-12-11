package ma.aquaops.notifications.center;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/**
 * Notification persistee (T-11). Elle est partagee par tous les utilisateurs autorises a la voir :
 * l'etat de lecture, personnel, est dans {@link NotificationReadEntity}.
 * La cle de deduplication est unique : un meme evenement relu dans Kafka ne cree jamais une seconde ligne.
 */
@Entity
@Table(
    name = "notification",
    uniqueConstraints = @UniqueConstraint(name = "uk_notification_dedup_key", columnNames = "dedup_key"),
    indexes = {
        @Index(name = "ix_notification_occurred_at", columnList = "occurred_at"),
        @Index(name = "ix_notification_dedup_group", columnList = "dedup_group, occurred_at"),
        @Index(name = "ix_notification_incident", columnList = "incident_id")
    })
public class NotificationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    /** INCIDENT_CREATED ... INCIDENT_CLOSED, ou ANOMALY_DETECTED. */
    @Column(nullable = false, length = 40)
    public String type;

    /** INCIDENT ou ANOMALY. */
    @Column(nullable = false, length = 20)
    public String category;

    /** LOW, MEDIUM, HIGH, CRITICAL ; nul si l'evenement ne la precise pas. */
    @Column(length = 10)
    public String severity;

    /** Rang de la criticite (0 inconnue, 1 faible ... 4 critique) : sert au tri. */
    @Column(name = "severity_rank", nullable = false)
    public int severityRank;

    @Column(nullable = false, length = 200)
    public String title;

    @Column(nullable = false, length = 1000)
    public String message;

    /** Topic Kafka d'origine. */
    @Column(nullable = false, length = 40)
    public String source;

    @Column(name = "zone_id")
    public Integer zoneId;

    @Column(name = "incident_id")
    public Integer incidentId;

    @Column(name = "anomaly_id", length = 64)
    public String anomalyId;

    @Column(name = "sensor_id")
    public Integer sensorId;

    /** Etat de l'incident apres l'evenement (OPEN ... CLOSED). */
    @Column(name = "incident_status", length = 20)
    public String incidentStatus;

    /** Technicien assigne : un technicien ne voit que les notifications qui le concernent. */
    @Column(name = "assigned_to", length = 100)
    public String assignedTo;

    @Column(length = 100)
    public String actor;

    // Identité stable Keycloak : jamais une adresse ni un rôle mutable.
    @Column(name = "recipient_id", length = 128)
    public String recipientId;
    @Column(name = "recipient_name", length = 100)
    public String recipientName;
    @Column(name = "sender_id", length = 128)
    public String senderId;

    @Column(name = "dedup_key", nullable = false, length = 255)
    public String dedupKey;

    /** Groupe de deduplication par fenetre (anomalie persistante) ; nul si l'evenement n'en releve pas. */
    @Column(name = "dedup_group", length = 255)
    public String dedupGroup;

    /** Horodatage de l'evenement (occurredAt ou detectedAt du contrat). */
    @Column(name = "occurred_at", nullable = false)
    public Instant occurredAt;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    /** Evenement d'origine, tel que recu (JSON). */
    @Column(columnDefinition = "TEXT")
    public String payload;
}
