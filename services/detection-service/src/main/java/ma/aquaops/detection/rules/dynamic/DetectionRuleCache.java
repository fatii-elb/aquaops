package ma.aquaops.detection.rules.dynamic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class DetectionRuleCache {

    private static final Logger log =
            LoggerFactory.getLogger(DetectionRuleCache.class);

    private final DetectionRuleRepository repository;
    private final JsonMapper jsonMapper;
    private volatile List<DetectionRuleDefinition> definitions = List.of();

    public DetectionRuleCache(
            DetectionRuleRepository repository,
            JsonMapper jsonMapper) {
        this.repository = repository;
        this.jsonMapper = jsonMapper;
    }

    public List<DetectionRuleDefinition> forZone(Integer zoneId) {
        Map<String, DetectionRuleDefinition> zoneRules = new HashMap<>();
        List<DetectionRuleDefinition> defaults = new ArrayList<>();
        for (DetectionRuleDefinition definition : definitions) {
            if (definition.scopeZoneId() != null
                    && definition.scopeZoneId().equals(zoneId)) {
                zoneRules.put(definition.anomalyType(), definition);
            } else if (definition.scopeZoneId() == null) {
                defaults.add(definition);
            }
        }
        defaults.removeIf(rule -> zoneRules.containsKey(rule.anomalyType()));
        defaults.addAll(zoneRules.values());
        return defaults.stream()
                .filter(DetectionRuleDefinition::enabled)
                .sorted(Comparator.comparing(DetectionRuleDefinition::ruleId))
                .toList();
    }

    public Set<String> managedAnomalyTypes() {
        Set<String> types = new HashSet<>();
        for (DetectionRuleDefinition definition : definitions) {
            types.add(definition.anomalyType());
        }
        return Set.copyOf(types);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void loadAtStartup() {
        refresh();
    }

    @Scheduled(fixedDelayString = "${detection.rules.refresh-ms:10000}",
            initialDelayString = "${detection.rules.refresh-ms:10000}")
    public synchronized void refresh() {
        try {
            List<DetectionRuleDefinition> loaded = new ArrayList<>();
            for (DetectionRuleEntity entity : repository.findAllByOrderByRuleIdAsc()) {
                DetectionRuleCondition[] conditions = jsonMapper.readValue(
                        entity.conditionsJson, DetectionRuleCondition[].class);
                validate(entity, conditions);
                loaded.add(new DetectionRuleDefinition(
                        entity.ruleId,
                        entity.version,
                        entity.name,
                        entity.anomalyType,
                        entity.scopeZoneId,
                        entity.conditionOperator,
                        List.of(conditions),
                        entity.persistenceSeconds,
                        entity.cooldownSeconds,
                        entity.hysteresisPercent,
                        entity.minSensors,
                        entity.maxConditionSkewSeconds,
                        entity.severity,
                        entity.enabled));
            }
            definitions = List.copyOf(loaded);
        } catch (RuntimeException e) {
            if (definitions.isEmpty()) {
                throw e;
            }
            log.error("Chargement des regles impossible; anciennes regles conservees", e);
        }
    }

    private static void validate(
            DetectionRuleEntity entity,
            DetectionRuleCondition[] conditions) {
        if (entity.ruleId == null || entity.ruleId.isBlank()
                || entity.version < 1
                || entity.name == null || entity.name.isBlank()
                || entity.anomalyType == null || entity.anomalyType.isBlank()
                || entity.persistenceSeconds < 0
                || entity.cooldownSeconds < 0
                || !Double.isFinite(entity.hysteresisPercent)
                || entity.hysteresisPercent < 0
                || entity.hysteresisPercent > 50
                || entity.minSensors < 1
                || entity.minSensors > 100
                || entity.maxConditionSkewSeconds < 0
                || conditions == null || conditions.length == 0) {
            throw new IllegalStateException(
                    "Invalid detection rule configuration: " + entity.ruleId);
        }
        if (!"AND".equals(entity.conditionOperator)
                && !"OR".equals(entity.conditionOperator)) {
            throw new IllegalStateException(
                    "Invalid condition operator for rule " + entity.ruleId);
        }
        for (DetectionRuleCondition condition : conditions) {
            if (condition.metric() == null
                    || condition.effectiveWindowSeconds() < 1
                    || condition.effectiveMinimumSamples() < 1
                    || !Set.of("LAST", "AVG", "MIN", "MAX")
                    .contains(condition.effectiveAggregation())
                    || !Set.of("PRESSURE", "FLOW", "LEVEL", "PUMP_STATE")
                    .contains(condition.metric())) {
                throw new IllegalStateException(
                        "Invalid condition in detection rule " + entity.ruleId);
            }
            if ("PUMP_STATE".equals(condition.metric())) {
                if (condition.state() == null
                        || !"EQ".equals(condition.operator())) {
                    throw new IllegalStateException(
                            "Pump state conditions require EQ and state in rule "
                                    + entity.ruleId);
                }
            } else if (condition.value() == null
                    || !Double.isFinite(condition.value())
                    || !Set.of("LT", "LTE", "GT", "GTE", "EQ")
                    .contains(condition.operator())) {
                throw new IllegalStateException(
                        "Numeric conditions require a finite value and valid operator in rule "
                                + entity.ruleId);
            }
        }
    }
}
