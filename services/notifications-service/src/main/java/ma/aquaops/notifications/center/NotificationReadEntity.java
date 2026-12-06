package ma.aquaops.notifications.center;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/** Etat de lecture personnel : une ligne = « cet utilisateur a lu cette notification ». */
@Entity
@Table(
    name = "notification_read",
    uniqueConstraints = @UniqueConstraint(name = "uk_notification_read_user", columnNames = {"notification_id", "user_id"}))
public class NotificationReadEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "notification_id", nullable = false)
    public Long notificationId;

    /** Identifiant Keycloak de l'utilisateur (claim sub). */
    @Column(name = "user_id", nullable = false, length = 100)
    public String userId;

    @Column(name = "read_at", nullable = false)
    public Instant readAt;

    protected NotificationReadEntity() {
    }

    public NotificationReadEntity(Long notificationId, String userId, Instant readAt) {
        this.notificationId = notificationId;
        this.userId = userId;
        this.readAt = readAt;
    }
}
