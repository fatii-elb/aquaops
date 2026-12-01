package ma.aquaops.detection.ruleadmin;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DetectionRuleVersionRepository extends JpaRepository<DetectionRuleVersion, Long> {

    List<DetectionRuleVersion> findByRuleIdOrderByRevisionDesc(Long ruleId);

    Optional<DetectionRuleVersion> findByRuleIdAndRevision(Long ruleId, int revision);
}
