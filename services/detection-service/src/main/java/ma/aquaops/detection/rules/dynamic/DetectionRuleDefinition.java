package ma.aquaops.detection.rules.dynamic;

import java.util.List;

public record DetectionRuleDefinition(
        String ruleId,
        int version,
        String name,
        String anomalyType,
        Integer scopeZoneId,
        String conditionOperator,
        List<DetectionRuleCondition> conditions,
        int persistenceSeconds,
        int cooldownSeconds,
        double hysteresisPercent,
        int minSensors,
        int maxConditionSkewSeconds,
        String severity,
        boolean enabled) {
}
