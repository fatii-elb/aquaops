package ma.aquaops.detection.ruleadmin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import ma.aquaops.detection.rules.dynamic.DetectionRuleCondition;
import org.junit.jupiter.api.Test;

/** Correspondance regle d'administration -> regle du moteur, sans Spring ni base. */
class EngineRuleMapperTests {

    private static final String LEAK_DEFAULT_ID = "c0a80123-4567-489a-8abc-1234567890ab";
    private static final String LOW_LEVEL_DEFAULT_ID = "c0a80123-4567-489a-8abc-1234567890ac";
    private static final String PUMP_DEFAULT_ID = "c0a80123-4567-489a-8abc-1234567890ad";

    private static RuleSettings leakSettings() {
        return new RuleSettings("AND", List.of(
                new RuleSettings.Condition("PRESSURE", "LT", 2.0, "MAX", 10L),
                new RuleSettings.Condition("FLOW", "GT", 40.0, "LAST", 10L)),
                10L, 10L, null, null, null, null, null);
    }

    private static RuleSnapshot leak(Integer zoneId, RuleSettings settings) {
        return new RuleSnapshot("LEAK_PROBABLE", "Fuite probable", "d", RuleType.MULTI_CRITERIA, zoneId,
                "CRITICAL", true, settings);
    }

    private static RuleSnapshot lowLevel(Integer zoneId, RuleSettings settings) {
        return new RuleSnapshot("LOW_LEVEL", "Niveau bas", "d", RuleType.THRESHOLD, zoneId, "LOW", true, settings);
    }

    private static RuleSettings levelSettings(double threshold) {
        return new RuleSettings(null, List.of(new RuleSettings.Condition("LEVEL", "LT", threshold, "LAST", null)),
                null, 1L, null, null, null, null, null);
    }

    @Test
    void leakDefaultReusesTheEngineRuleIdAndTheEngineAnomalyType() {
        EngineRuleMapper.Projection p = EngineRuleMapper.project(leak(null, leakSettings())).orElseThrow();

        assertEquals(LEAK_DEFAULT_ID, p.ruleId());
        assertEquals("LEAK_SUSPECTED", p.anomalyType());
        assertNull(p.scopeZoneId());
        assertEquals("AND", p.conditionOperator());
        assertEquals(10, p.persistenceSeconds());
        assertEquals("CRITICAL", p.severity());
        assertTrue(p.enabled());
        assertEquals(2, p.conditions().size());

        DetectionRuleCondition pressure = p.conditions().get(0);
        assertEquals("PRESSURE", pressure.metric());
        assertEquals("LT", pressure.operator());
        assertEquals(2.0, pressure.value());
        assertEquals("MAX", pressure.aggregation());
        assertEquals(10, pressure.windowSeconds());
        assertEquals("bar", pressure.unit());

        DetectionRuleCondition flow = p.conditions().get(1);
        assertEquals("FLOW", flow.metric());
        assertEquals("LAST", flow.aggregation());
        assertEquals("m3/h", flow.unit());
    }

    @Test
    void lowLevelAndPumpDefaultsReuseTheirEngineRuleIds() {
        assertEquals(LOW_LEVEL_DEFAULT_ID,
                EngineRuleMapper.project(lowLevel(null, levelSettings(3.5))).orElseThrow().ruleId());

        RuleSnapshot pump = new RuleSnapshot("PUMP_FAULT", "Pompe", "d", RuleType.ASSET_STATE, null, "HIGH", true,
                new RuleSettings(null, null, null, 0L, null, null, null, null, "FAULT"));
        EngineRuleMapper.Projection p = EngineRuleMapper.project(pump).orElseThrow();
        assertEquals(PUMP_DEFAULT_ID, p.ruleId());
        assertEquals("PUMP_FAULT", p.anomalyType());
        DetectionRuleCondition c = p.conditions().get(0);
        assertEquals("PUMP_STATE", c.metric());
        assertEquals("EQ", c.operator());
        assertEquals("FAULT", c.state());
    }

    @Test
    void thresholdValueAndDefaultsAreCarriedOver() {
        EngineRuleMapper.Projection p = EngineRuleMapper.project(lowLevel(null, levelSettings(3.5))).orElseThrow();

        DetectionRuleCondition c = p.conditions().get(0);
        assertEquals(3.5, c.value());
        assertEquals("LAST", c.aggregation());
        assertEquals(1, c.windowSeconds());
        assertEquals(1, p.persistenceSeconds());
        assertEquals(0, p.cooldownSeconds());
        assertEquals(0.0, p.hysteresisPercent());
        assertEquals(1, p.minSensors());
        assertEquals("AND", p.conditionOperator());
        assertEquals(EngineRuleMapper.MAX_CONDITION_SKEW_SECONDS, p.maxConditionSkewSeconds());
    }

    @Test
    void aggregateDefaultsToAverageAsInTheApiContract() {
        RuleSettings settings = new RuleSettings(null,
                List.of(new RuleSettings.Condition("LEVEL", "LT", 3.0, null, 5L)),
                null, 1L, null, null, null, null, null);
        EngineRuleMapper.Projection p = EngineRuleMapper.project(lowLevel(null, settings)).orElseThrow();
        assertEquals("AVG", p.conditions().get(0).aggregation());
        assertEquals(5, p.conditions().get(0).windowSeconds());
    }

    @Test
    void conditionWindowFallsBackToTheRuleWindow() {
        RuleSettings settings = new RuleSettings("AND", List.of(
                new RuleSettings.Condition("PRESSURE", "LT", 2.0, "MIN", null),
                new RuleSettings.Condition("FLOW", "GT", 40.0, "LAST", 4L)),
                12L, 12L, null, null, null, null, null);
        EngineRuleMapper.Projection p = EngineRuleMapper.project(leak(null, settings)).orElseThrow();
        assertEquals(12, p.conditions().get(0).windowSeconds());
        assertEquals(4, p.conditions().get(1).windowSeconds());
    }

    @Test
    void advancedParametersAreCarriedOver() {
        RuleSettings settings = new RuleSettings("OR", List.of(
                new RuleSettings.Condition("PRESSURE", "LT", 2.0, "AVG", 10L),
                new RuleSettings.Condition("FLOW", "GT", 40.0, "AVG", 10L)),
                10L, 20L, 300L, 10.0, 2, null, null);
        EngineRuleMapper.Projection p = EngineRuleMapper.project(leak(null, settings)).orElseThrow();
        assertEquals("OR", p.conditionOperator());
        assertEquals(20, p.persistenceSeconds());
        assertEquals(300, p.cooldownSeconds());
        assertEquals(10.0, p.hysteresisPercent());
        assertEquals(2, p.minSensors());
    }

    @Test
    void zoneOverrideGetsAStableIdOfItsOwnAndKeepsItsZone() {
        EngineRuleMapper.Projection a = EngineRuleMapper.project(lowLevel(7, levelSettings(3.0))).orElseThrow();
        EngineRuleMapper.Projection again = EngineRuleMapper.project(lowLevel(7, levelSettings(9.0))).orElseThrow();
        EngineRuleMapper.Projection other = EngineRuleMapper.project(lowLevel(8, levelSettings(3.0))).orElseThrow();

        assertEquals(7, a.scopeZoneId());
        assertEquals(a.ruleId(), again.ruleId());
        assertNotEquals(a.ruleId(), other.ruleId());
        assertNotEquals(LOW_LEVEL_DEFAULT_ID, a.ruleId());
        assertEquals(EngineRuleMapper.zoneRuleId("LOW_LEVEL", 7), a.ruleId());
    }

    @Test
    void disabledRuleIsCarriedOverAsDisabled() {
        RuleSnapshot disabled = new RuleSnapshot("LOW_LEVEL", "Niveau bas", "d", RuleType.THRESHOLD, null, "LOW",
                false, levelSettings(3.0));
        assertFalse(EngineRuleMapper.project(disabled).orElseThrow().enabled());
    }

    @Test
    void typesTheEngineCannotEvaluateAreNotProjected() {
        RuleSettings silence = new RuleSettings(null, null, null, null, null, null, null, 30L, null);
        assertEquals(Optional.empty(), EngineRuleMapper.project(new RuleSnapshot("SENSOR_SILENCE", "Silence", "d",
                RuleType.SILENCE, null, "MEDIUM", true, silence)));

        for (RuleType type : new RuleType[] {RuleType.VARIATION, RuleType.BASELINE_DEVIATION, RuleType.SILENCE}) {
            assertEquals(Optional.empty(), EngineRuleMapper.project(new RuleSnapshot("LOW_LEVEL", "Niveau", "d",
                    type, null, "LOW", true, levelSettings(3.0))), type.name());
        }
    }

    @Test
    void unknownCodeIsNotProjected() {
        assertTrue(EngineRuleMapper.project(new RuleSnapshot("AUTRE_REGLE", "Autre", "d", RuleType.THRESHOLD, null,
                "LOW", true, levelSettings(3.0))).isEmpty());
    }

    @Test
    void valuesTheEngineWouldRejectAreNotProjected() {
        // DetectionRuleCache refuserait ces regles et garderait les anciennes pour tout le monde.
        RuleSettings badHysteresis = new RuleSettings("AND", List.of(
                new RuleSettings.Condition("PRESSURE", "LT", 2.0, "MAX", 10L),
                new RuleSettings.Condition("FLOW", "GT", 40.0, "LAST", 10L)),
                10L, 10L, null, 60.0, null, null, null);
        assertTrue(EngineRuleMapper.project(leak(null, badHysteresis)).isEmpty());

        RuleSettings badQuorum = new RuleSettings("AND", leakSettings().conditions(), 10L, 10L, null, null, 0, null, null);
        assertTrue(EngineRuleMapper.project(leak(null, badQuorum)).isEmpty());

        RuleSettings negativePersistence = new RuleSettings("AND", leakSettings().conditions(), 10L, -1L, null, null,
                null, null, null);
        assertTrue(EngineRuleMapper.project(leak(null, negativePersistence)).isEmpty());

        RuleSettings badAggregate = new RuleSettings(null,
                List.of(new RuleSettings.Condition("LEVEL", "LT", 3.0, "MEDIAN", null)),
                null, 1L, null, null, null, null, null);
        assertTrue(EngineRuleMapper.project(lowLevel(null, badAggregate)).isEmpty());

        RuleSettings missingValue = new RuleSettings(null,
                List.of(new RuleSettings.Condition("LEVEL", "LT", null, "LAST", null)),
                null, 1L, null, null, null, null, null);
        assertTrue(EngineRuleMapper.project(lowLevel(null, missingValue)).isEmpty());

        RuleSettings noConditions = new RuleSettings(null, List.of(), null, 1L, null, null, null, null, null);
        assertTrue(EngineRuleMapper.project(lowLevel(null, noConditions)).isEmpty());

        assertTrue(EngineRuleMapper.project(new RuleSnapshot("LOW_LEVEL", "Niveau", "d", RuleType.THRESHOLD, null,
                "URGENT", true, levelSettings(3.0))).isEmpty());
    }

    @Test
    void nullInputsAreIgnored() {
        assertTrue(EngineRuleMapper.project(null).isEmpty());
        assertTrue(EngineRuleMapper.project(new RuleSnapshot("LOW_LEVEL", "Niveau", "d", RuleType.THRESHOLD, null,
                "LOW", true, null)).isEmpty());
    }
}
