package ma.aquaops.detection.rules.dynamic;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DetectionRuleStateRepository
        extends JpaRepository<DetectionRuleStateEntity, Long> {

    Optional<DetectionRuleStateEntity> findByRuleIdAndZoneId(
            String ruleId,
            Integer zoneId);
}
