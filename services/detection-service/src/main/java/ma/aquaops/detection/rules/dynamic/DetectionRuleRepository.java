package ma.aquaops.detection.rules.dynamic;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DetectionRuleRepository
        extends JpaRepository<DetectionRuleEntity, String> {

    List<DetectionRuleEntity> findAllByOrderByRuleIdAsc();
}
