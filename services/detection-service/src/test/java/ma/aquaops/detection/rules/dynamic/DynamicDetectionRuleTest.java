package ma.aquaops.detection.rules.dynamic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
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

class DynamicDetectionRuleTest {

    private static final String RULE_ID =
            "c0a80123-4567-489a-8abc-1234567890ab";
    private static final Instant START =
            Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void persistsRuleWindowAcrossEvaluatorRestartAndResolvesOnRecovery() {
        JsonMapper mapper = JsonMapper.builder().build();
        DetectionRuleRepository rules = mock(DetectionRuleRepository.class);
        DetectionRuleStateRepository states =
                mock(DetectionRuleStateRepository.class);
        ThresholdCache thresholds = mock(ThresholdCache.class);
        AnomalyRecoveryListener recovery = mock(AnomalyRecoveryListener.class);
        Map<String, DetectionRuleStateEntity> stored = new HashMap<>();
        when(rules.findAllByOrderByRuleIdAsc()).thenReturn(List.of(leakRule(mapper)));
        when(states.findByRuleIdAndZoneId(RULE_ID, 3))
                .thenAnswer(invocation -> Optional.ofNullable(stored.get("3")));
        when(states.save(any(DetectionRuleStateEntity.class)))
                .thenAnswer(invocation -> {
                    DetectionRuleStateEntity entity =
                            invocation.getArgument(0);
                    stored.put(entity.zoneId.toString(), entity);
                    return entity;
                });

        DetectionRuleCache cache = new DetectionRuleCache(rules, mapper);
        cache.refresh();
        Clock clock = Clock.fixed(START.plusSeconds(10), ZoneOffset.UTC);
        DynamicDetectionRule first = new DynamicDetectionRule(
                cache, states, mapper, clock, thresholds);
        first.setRecoveryListener(recovery);

        assertTrue(first.evaluate(reading("PRESSURE", 1.5, 0)).isEmpty());
        assertTrue(first.evaluate(reading("FLOW", 45.0, 0)).isEmpty());

        DynamicDetectionRule restarted = new DynamicDetectionRule(
                cache, states, mapper, clock, thresholds);
        restarted.setRecoveryListener(recovery);
        var anomalies = restarted.evaluate(reading("PRESSURE", 1.4, 10));

        assertEquals(1, anomalies.size());
        assertEquals("LEAK_SUSPECTED", anomalies.get(0).type());
        assertEquals(RULE_ID, anomalies.get(0).ruleId());
        assertEquals(1, anomalies.get(0).ruleVersion());
        assertEquals("CRITICAL", anomalies.get(0).severity());
        assertEquals(1.4, anomalies.get(0).evidence().get("PRESSURE"));

        assertTrue(restarted.evaluate(reading("PRESSURE", 2.2, 11)).isEmpty());
        verify(recovery).onRecovered(3, "LEAK_SUSPECTED");
    }

    @Test
    void requiresConditionsFromTheSameZone() {
        JsonMapper mapper = JsonMapper.builder().build();
        DetectionRuleRepository rules = mock(DetectionRuleRepository.class);
        DetectionRuleStateRepository states =
                mock(DetectionRuleStateRepository.class);
        when(rules.findAllByOrderByRuleIdAsc()).thenReturn(List.of(leakRule(mapper)));
        when(states.findByRuleIdAndZoneId(any(), any()))
                .thenReturn(Optional.empty());
        when(states.save(any(DetectionRuleStateEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        DetectionRuleCache cache = new DetectionRuleCache(rules, mapper);
        cache.refresh();
        DynamicDetectionRule evaluator = new DynamicDetectionRule(
                cache, states, mapper,
                Clock.fixed(START, ZoneOffset.UTC),
                mock(ThresholdCache.class));

        evaluator.evaluate(reading("PRESSURE", 1.5, 0));
        var anomalies = evaluator.evaluate(reading("FLOW", 45.0, 0, 4));

        assertTrue(anomalies.isEmpty());
    }

    private static DetectionRuleEntity leakRule(JsonMapper mapper) {
        DetectionRuleEntity entity = new DetectionRuleEntity();
        entity.ruleId = RULE_ID;
        entity.name = "Probable leak";
        entity.anomalyType = "LEAK_SUSPECTED";
        entity.conditionOperator = "AND";
        entity.conditionsJson = mapper.writeValueAsString(List.of(
                new DetectionRuleCondition(
                        "PRESSURE", "LT", 2.0, null,
                        "LAST", 30, 1, "bar"),
                new DetectionRuleCondition(
                        "FLOW", "GT", 40.0, null,
                        "LAST", 30, 1, "m3/h")));
        entity.persistenceSeconds = 10;
        entity.maxConditionSkewSeconds = 30;
        entity.severity = "CRITICAL";
        entity.enabled = true;
        entity.version = 1;
        return entity;
    }

    private static SensorReading reading(
            String type,
            double value,
            long seconds) {
        return reading(type, value, seconds, 3);
    }

    private static SensorReading reading(
            String type,
            double value,
            long seconds,
            int zoneId) {
        return new SensorReading(
                "1", 12, zoneId, type, value,
                "PRESSURE".equals(type) ? "bar" : "m3/h",
                null, START.plusSeconds(seconds));
    }
}
