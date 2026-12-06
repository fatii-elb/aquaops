package ma.aquaops.detection.rules.dynamic;

import java.util.List;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import ma.aquaops.detection.threshold.ZoneThresholds;

@Component
@Order(0)
public class DetectionRuleBootstrap implements ApplicationRunner {

    private final DetectionRuleRepository repository;
    private final DetectionRuleVersionRepository versionRepository;
    private final JsonMapper jsonMapper;
    private final ZoneThresholds thresholds;

    public DetectionRuleBootstrap(
            DetectionRuleRepository repository,
            DetectionRuleVersionRepository versionRepository,
            JsonMapper jsonMapper,
            ZoneThresholds thresholds) {
        this.repository = repository;
        this.versionRepository = versionRepository;
        this.jsonMapper = jsonMapper;
        this.thresholds = thresholds;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (repository.count() == 0) {
            repository.saveAll(List.of(
                    rule("c0a80123-4567-489a-8abc-1234567890ab",
                            "Fuite probable", "LEAK_SUSPECTED",
                            List.of(
                                    condition("PRESSURE", "LT",
                                            thresholds.leakMinPressure(), null, "bar",
                                            Math.toIntExact(thresholds.leakDurationSeconds()), 2),
                                    condition("FLOW", "GT",
                                            thresholds.leakMaxFlow(), null, "m3/h")),
                            0, "CRITICAL"),
                    rule("c0a80123-4567-489a-8abc-1234567890ac",
                            "Niveau bas", "LOW_LEVEL",
                            List.of(condition("LEVEL", "LT",
                                    thresholds.tankMinLevel(), null, "m")),
                            0, "LOW"),
                    rule("c0a80123-4567-489a-8abc-1234567890ad",
                            "Défaut de pompe", "PUMP_FAULT",
                            List.of(condition("PUMP_STATE", "EQ",
                                    null, "FAULT", null)),
                            0, "HIGH")));
        }
        for (DetectionRuleEntity rule : repository.findAllByOrderByRuleIdAsc()) {
            DetectionRuleVersionId id =
                    new DetectionRuleVersionId(rule.ruleId, rule.version);
            if (versionRepository.existsById(id)) {
                continue;
            }
            DetectionRuleVersionEntity version = new DetectionRuleVersionEntity();
            version.ruleId = rule.ruleId;
            version.version = rule.version;
            version.snapshotJson = jsonMapper.writeValueAsString(rule);
            version.differenceJson = "{}";
            version.authoredBy = "system";
            version.changeReason = "Bootstrap snapshot of current rule";
            version.createdAt = java.time.Instant.now();
            versionRepository.save(version);
        }
    }

    private DetectionRuleEntity rule(
            String id,
            String name,
            String type,
            List<DetectionRuleCondition> conditions,
            long persistenceSeconds,
            String severity) {
        DetectionRuleEntity entity = new DetectionRuleEntity();
        entity.ruleId = UUID.fromString(id).toString();
        entity.version = 1;
        entity.name = name;
        entity.anomalyType = type;
        entity.conditionOperator = "AND";
        entity.persistenceSeconds = Math.toIntExact(persistenceSeconds);
        entity.cooldownSeconds = 0;
        entity.hysteresisPercent = 0;
        entity.minSensors = 1;
        entity.maxConditionSkewSeconds = 30;
        entity.severity = severity;
        entity.enabled = true;
        entity.conditionsJson = jsonMapper.writeValueAsString(conditions);
        return entity;
    }

    private DetectionRuleCondition condition(
            String metric,
            String operator,
            Double value,
            String state,
            String unit) {
        return new DetectionRuleCondition(
                metric, operator, value, state, "LAST", 30, 1, unit);
    }

    private DetectionRuleCondition condition(
            String metric,
            String operator,
            Double value,
            String state,
            String unit,
            int persistenceSeconds,
            int minimumSamples) {
        return new DetectionRuleCondition(
                metric, operator, value, state, "LAST", 30,
                minimumSamples, unit, persistenceSeconds);
    }
}
