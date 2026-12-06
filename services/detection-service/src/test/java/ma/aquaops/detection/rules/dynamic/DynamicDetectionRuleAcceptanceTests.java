package ma.aquaops.detection.rules.dynamic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ma.aquaops.detection.engine.AnomalyRecoveryListener;
import ma.aquaops.detection.model.SensorReading;
import ma.aquaops.detection.threshold.ThresholdCache;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class DynamicDetectionRuleAcceptanceTests {

    private static final String RULE_ID =
            "c0a80123-4567-489a-8abc-1234567890ae";
    private static final Instant START =
            Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void requiresCoverageFromTheConfiguredNumberOfIndependentSensors() {
        JsonMapper mapper = JsonMapper.builder().build();
        DetectionRuleCondition pressure = new DetectionRuleCondition(
                "PRESSURE", "LT", 2.0, null,
                "LAST", 30, 2, "bar");
        RuleHarness harness = harness(
                mapper, rule(mapper, List.of(pressure), 0, 2, 0));

        assertTrue(harness.rule().evaluate(reading(11, "PRESSURE", 1.5, 0)).isEmpty());
        assertTrue(harness.rule().evaluate(reading(11, "PRESSURE", 1.4, 1)).isEmpty());
        assertTrue(harness.rule().evaluate(reading(12, "PRESSURE", 1.5, 1)).isEmpty());

        var anomalies = harness.rule().evaluate(reading(12, "PRESSURE", 1.4, 2));

        assertEquals(1, anomalies.size());
    }

    @Test
    void appliesHysteresisAndPersistsCooldownAcrossEvaluatorRestart() {
        JsonMapper mapper = JsonMapper.builder().build();
        DetectionRuleCondition pressure = new DetectionRuleCondition(
                "PRESSURE", "LT", 2.0, null,
                "LAST", 30, 1, "bar");
        RuleHarness harness = harness(
                mapper, rule(mapper, List.of(pressure), 10, 1, 25));
        AnomalyRecoveryListener recovery = mock(AnomalyRecoveryListener.class);
        harness.rule().setRecoveryListener(recovery);

        assertEquals(1, harness.rule().evaluate(
                reading(11, "PRESSURE", 1.5, 0)).size());
        assertTrue(harness.rule().evaluate(
                reading(11, "PRESSURE", 2.2, 5)).isEmpty());
        assertTrue(harness.rule().evaluate(
                reading(11, "PRESSURE", 2.6, 6)).isEmpty());
        verify(recovery).onRecovered(3, "LEAK_SUSPECTED");

        DynamicDetectionRule restarted = harness.rule();
        assertTrue(restarted.evaluate(
                reading(11, "PRESSURE", 1.5, 10)).isEmpty());
        assertEquals(1, restarted.evaluate(
                reading(11, "PRESSURE", 1.5, 16)).size());
    }

    private static RuleHarness harness(
            JsonMapper mapper,
            DetectionRuleEntity entity) {
        DetectionRuleRepository rules = mock(DetectionRuleRepository.class);
        DetectionRuleStateRepository states =
                mock(DetectionRuleStateRepository.class);
        Map<String, DetectionRuleStateEntity> stored = new HashMap<>();
        when(rules.findAllByOrderByRuleIdAsc()).thenReturn(List.of(entity));
        when(states.findByRuleIdAndZoneId(anyString(), anyInt()))
                .thenAnswer(invocation -> Optional.ofNullable(
                        stored.get(invocation.getArgument(1).toString())));
        when(states.save(any(DetectionRuleStateEntity.class)))
                .thenAnswer(invocation -> {
                    DetectionRuleStateEntity state = invocation.getArgument(0);
                    stored.put(state.zoneId.toString(), state);
                    return state;
                });
        DetectionRuleCache cache = new DetectionRuleCache(rules, mapper);
        cache.refresh();
        return new RuleHarness(new DynamicDetectionRule(
                cache,
                states,
                mapper,
                Clock.fixed(START, ZoneOffset.UTC),
                mock(ThresholdCache.class)));
    }

    private static DetectionRuleEntity rule(
            JsonMapper mapper,
            List<DetectionRuleCondition> conditions,
            int cooldownSeconds) {
        return rule(mapper, conditions, cooldownSeconds, 1, 0);
    }

    private static DetectionRuleEntity rule(
            JsonMapper mapper,
            List<DetectionRuleCondition> conditions,
            int cooldownSeconds,
            int minSensors,
            double hysteresisPercent) {
        DetectionRuleEntity entity = new DetectionRuleEntity();
        entity.ruleId = RULE_ID;
        entity.version = 1;
        entity.name = "Acceptance rule";
        entity.anomalyType = "LEAK_SUSPECTED";
        entity.conditionOperator = "AND";
        entity.conditionsJson = mapper.writeValueAsString(conditions);
        entity.persistenceSeconds = 0;
        entity.cooldownSeconds = cooldownSeconds;
        entity.minSensors = minSensors;
        entity.hysteresisPercent = hysteresisPercent;
        entity.maxConditionSkewSeconds = 30;
        entity.severity = "CRITICAL";
        entity.enabled = true;
        return entity;
    }

    private static SensorReading reading(
            int sensorId,
            String metric,
            double value,
            long seconds) {
        return new SensorReading(
                "1",
                sensorId,
                3,
                metric,
                value,
                "PRESSURE".equals(metric) ? "bar" : "m3/h",
                null,
                START.plusSeconds(seconds));
    }

    private record RuleHarness(DynamicDetectionRule rule) {}
}
