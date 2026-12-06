package ma.aquaops.detection.ruleadmin;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface DetectionRuleRepository extends JpaRepository<DetectionRule, Long>, JpaSpecificationExecutor<DetectionRule> {

    Optional<DetectionRule> findByCodeAndScopeKey(String code, String scopeKey);

    List<DetectionRule> findByZoneIdIsNullOrderByCodeAsc();

    List<DetectionRule> findByZoneId(Integer zoneId);
}
