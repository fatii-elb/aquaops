package ma.aquaops.notifications.center;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

public interface NotificationReadRepository extends JpaRepository<NotificationReadEntity, Long> {

    Optional<NotificationReadEntity> findByNotificationIdAndUserId(Long notificationId, String userId);

    List<NotificationReadEntity> findByUserIdAndNotificationIdIn(String userId, Collection<Long> notificationIds);

    /** Transaction propre : l'appelant (marquer non lue) n'en ouvre pas. */
    @Transactional
    long deleteByNotificationIdAndUserId(Long notificationId, String userId);
}
