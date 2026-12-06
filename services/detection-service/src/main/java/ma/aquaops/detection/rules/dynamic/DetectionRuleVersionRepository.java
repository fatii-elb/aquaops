package ma.aquaops.detection.rules.dynamic;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DetectionRuleVersionRepository
        extends JpaRepository<DetectionRuleVersionEntity, DetectionRuleVersionId> {
}
