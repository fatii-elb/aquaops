package ma.aquaops.notifications.center;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationReadRepository extends JpaRepository<NotificationReadEntity, Long> {

    Optional<NotificationReadEntity> findByNotificationIdAndUserId(Long notificationId, String userId);

    List<NotificationReadEntity> findByUserIdAndNotificationIdIn(String userId, Collection<Long> notificationIds);

    long deleteByNotificationIdAndUserId(Long notificationId, String userId);
}
