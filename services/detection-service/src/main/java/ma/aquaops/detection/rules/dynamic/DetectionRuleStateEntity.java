package ma.aquaops.detection.rules.dynamic;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

@Entity
@Table(name = "detection_rule_state",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_detection_rule_state_rule_zone",
                columnNames = {"rule_id", "zone_id"}),
        indexes = @Index(name = "idx_detection_rule_state_zone", columnList = "zone_id"))
public class DetectionRuleStateEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "rule_id", nullable = false, length = 36)
    public String ruleId;

    @Column(name = "zone_id", nullable = false)
    public Integer zoneId;

    @Column(nullable = false, length = 20)
    public String state;

    @Column(name = "state_json", nullable = false, columnDefinition = "text")
    public String stateJson;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;
}
