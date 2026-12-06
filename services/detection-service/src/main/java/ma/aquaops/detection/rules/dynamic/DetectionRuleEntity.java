package ma.aquaops.detection.rules.dynamic;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "detection_rule")
public class DetectionRuleEntity {

    @Id
    @Column(name = "rule_id", length = 36)
    public String ruleId;

    @Column(nullable = false, length = 120)
    public String name;

    @Column(name = "anomaly_type", nullable = false, length = 80)
    public String anomalyType;

    @Column(name = "scope_zone_id")
    public Integer scopeZoneId;

    @Column(name = "condition_operator", nullable = false, length = 3)
    public String conditionOperator;

    @Column(name = "conditions_json", nullable = false, columnDefinition = "text")
    public String conditionsJson;

    @Column(name = "persistence_seconds", nullable = false)
    public int persistenceSeconds;

    @Column(name = "cooldown_seconds", nullable = false)
    public int cooldownSeconds;

    @Column(name = "hysteresis_percent", nullable = false)
    public double hysteresisPercent;

    @Column(name = "min_sensors", nullable = false)
    public int minSensors = 1;

    @Column(name = "max_condition_skew_seconds", nullable = false)
    public int maxConditionSkewSeconds;

    @Column(nullable = false, length = 10)
    public String severity;

    @Column(nullable = false)
    public boolean enabled = true;

    @Column(name = "current_version", nullable = false)
    public int version = 1;
}
