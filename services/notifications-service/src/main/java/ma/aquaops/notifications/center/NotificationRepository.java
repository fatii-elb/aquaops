package ma.aquaops.notifications.center;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface NotificationRepository extends JpaRepository<NotificationEntity, Long>, JpaSpecificationExecutor<NotificationEntity> {

    boolean existsByDedupKey(String dedupKey);

    boolean existsByDedupGroupAndOccurredAtAfter(String dedupGroup, Instant after);

    /** Dernier technicien connu pour un incident (les evenements suivants n'ont pas toujours assignedTo). */
    Optional<NotificationEntity> findFirstByIncidentIdAndAssignedToIsNotNullOrderByIdDesc(Integer incidentId);
}
