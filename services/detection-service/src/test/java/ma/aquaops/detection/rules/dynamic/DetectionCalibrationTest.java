package ma.aquaops.detection.rules.dynamic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import ma.aquaops.detection.model.SensorReading;
import ma.aquaops.detection.threshold.ThresholdCache;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class DetectionCalibrationTest {

    private static final Instant START =
            Instant.parse("2026-01-01T00:00:00Z");
    private static final String RULE_ID =
            "c0a80123-4567-489a-8abc-1234567890ab";

    @Test
    void sweepsCandidateThresholdsAndWritesReproducibleReport()
            throws IOException {
        List<Scenario> scenarios = readScenarios().stream()
                .filter(scenario -> scenario.name().startsWith("leak_")
                        || scenario.name().equals("normal_reference")
                        || scenario.name().equals("load_peak"))
                .toList();
        List<CalibrationResult> results = new ArrayList<>();
        for (double pressure : List.of(1.8, 2.0, 2.2)) {
            for (double flow : List.of(38.0, 40.0, 44.0)) {
                for (int persistence : List.of(5, 10, 15)) {
                    results.add(runCandidate(
                            scenarios, pressure, flow, persistence));
                }
            }
        }

        CalibrationResult selected = results.stream()
                .filter(result -> result.falsePositives() == 0
                        && result.missedDetections() == 0)
                .min((left, right) -> Double.compare(
                        left.averageDelaySeconds(),
                        right.averageDelaySeconds()))
                .orElseThrow(() -> new AssertionError(
                        "No candidate met the labeled calibration scenarios"));
        assertTrue(selected.averageDelaySeconds() <= 10);

        Path report = Path.of("target", "calibration-report.csv");
        Files.createDirectories(report.getParent());
        List<String> rows = new ArrayList<>();
        rows.add("minPressureBar,maxFlowM3h,persistenceSeconds,falsePositives,"
                + "missedDetections,averageDelaySeconds");
        results.forEach(result -> rows.add(String.join(",",
                Double.toString(result.minPressure()),
                Double.toString(result.maxFlow()),
                Integer.toString(result.persistenceSeconds()),
                Integer.toString(result.falsePositives()),
                Integer.toString(result.missedDetections()),
                Double.toString(result.averageDelaySeconds()))));
        Files.write(report, rows);
    }

    @Test
    void replaysLabeledLowLevelAndPumpScenarios() throws IOException {
        List<Scenario> scenarios = readScenarios().stream()
                .filter(scenario -> scenario.name().startsWith("low_level_")
                        || scenario.name().startsWith("pump_"))
                .toList();

        for (Scenario scenario : scenarios) {
            DetectionRuleEntity rule = scenario.name().startsWith("low_level_")
                    ? simpleRule("LOW_LEVEL", "LEVEL", "LT", 2.0, null, "m")
                    : simpleRule(
                            "PUMP_FAULT", "PUMP_STATE", "EQ", null, "FAULT", null);
            DynamicDetectionRule evaluator = evaluator(rule);
            List<ma.aquaops.detection.model.Anomaly> anomalies =
                    scenario.readings().stream()
                            .flatMap(reading -> evaluator.evaluate(reading).stream())
                            .toList();

            assertEquals(scenario.expectedAnomaly(), !anomalies.isEmpty(),
                    scenario.name());
        }
    }

    @Test
    void writesPerZoneMetricsForAllLabeledRuleScenarios() throws IOException {
        Map<Integer, ZoneMetrics> metricsByZone = new TreeMap<>();
        for (Scenario scenario : readScenarios()) {
            DynamicDetectionRule evaluator = evaluatorFor(scenario.name());
            List<ma.aquaops.detection.model.Anomaly> anomalies =
                    scenario.readings().stream()
                            .flatMap(reading -> evaluator.evaluate(reading).stream())
                            .toList();
            int zoneId = scenario.readings().get(0).zoneId();
            ZoneMetrics metrics = metricsByZone.computeIfAbsent(
                    zoneId, ignored -> new ZoneMetrics());
            metrics.scenarios++;
            if (scenario.expectedAnomaly() && anomalies.isEmpty()) {
                metrics.missedDetections++;
            } else if (!scenario.expectedAnomaly() && !anomalies.isEmpty()) {
                metrics.falsePositives += anomalies.size();
            } else if (scenario.expectedAnomaly()) {
                metrics.delaySeconds += anomalies.get(0).measuredAt()
                        .getEpochSecond() - START.getEpochSecond();
                metrics.detectedScenarios++;
            }
        }

        List<String> rows = new ArrayList<>();
        rows.add("zoneId,scenarios,falsePositives,missedDetections,averageDelaySeconds");
        metricsByZone.forEach((zoneId, metrics) -> {
            double averageDelay = metrics.detectedScenarios == 0
                    ? 0 : metrics.delaySeconds / metrics.detectedScenarios;
            rows.add(String.join(",",
                    Integer.toString(zoneId),
                    Integer.toString(metrics.scenarios),
                    Integer.toString(metrics.falsePositives),
                    Integer.toString(metrics.missedDetections),
                    Double.toString(averageDelay)));
            assertEquals(0, metrics.falsePositives, "zone " + zoneId);
            assertEquals(0, metrics.missedDetections, "zone " + zoneId);
            assertTrue(averageDelay <= 10, "zone " + zoneId);
        });

        Path report = Path.of("target", "calibration-report-by-zone.csv");
        Files.createDirectories(report.getParent());
        Files.write(report, rows);
    }

    private static DynamicDetectionRule evaluatorFor(String scenario) {
        if (scenario.startsWith("low_level_")) {
            return evaluator(simpleRule(
                    "LOW_LEVEL", "LEVEL", "LT", 2.0, null, "m"));
        }
        if (scenario.startsWith("pump_")) {
            return evaluator(simpleRule(
                    "PUMP_FAULT", "PUMP_STATE", "EQ", null, "FAULT", null));
        }
        return evaluator(2.0, 40.0, 0);
    }

    private static CalibrationResult runCandidate(
            List<Scenario> scenarios,
            double minPressure,
            double maxFlow,
            int persistenceSeconds) {
        int falsePositives = 0;
        int missed = 0;
        double delayTotal = 0;
        int detected = 0;
        for (Scenario scenario : scenarios) {
            DynamicDetectionRule evaluator = evaluator(
                    minPressure, maxFlow, persistenceSeconds);
            List<ma.aquaops.detection.model.Anomaly> anomalies =
                    scenario.readings().stream()
                            .flatMap(reading -> evaluator.evaluate(reading).stream())
                            .toList();
            if (scenario.expectedAnomaly() && anomalies.isEmpty()) {
                missed++;
            } else if (!scenario.expectedAnomaly() && !anomalies.isEmpty()) {
                falsePositives += anomalies.size();
            } else if (scenario.expectedAnomaly()) {
                detected++;
                delayTotal += anomalies.get(0).measuredAt().getEpochSecond()
                        - START.getEpochSecond();
            }
        }
        double averageDelay = detected == 0 ? 0 : delayTotal / detected;
        return new CalibrationResult(
                minPressure, maxFlow, persistenceSeconds, falsePositives,
                missed, averageDelay);
    }

    private static DynamicDetectionRule evaluator(
            double minPressure,
            double maxFlow,
            int persistenceSeconds) {
        JsonMapper mapper = JsonMapper.builder().build();
        DetectionRuleEntity entity = new DetectionRuleEntity();
        entity.ruleId = RULE_ID;
        entity.version = 1;
        entity.name = "calibration";
        entity.anomalyType = "LEAK_SUSPECTED";
        entity.conditionOperator = "AND";
        entity.persistenceSeconds = persistenceSeconds;
        entity.maxConditionSkewSeconds = 30;
        entity.severity = "CRITICAL";
        entity.enabled = true;
        entity.conditionsJson = mapper.writeValueAsString(List.of(
                new DetectionRuleCondition(
                        "PRESSURE", "LT", minPressure, null,
                        "LAST", 30, 1, "bar"),
                new DetectionRuleCondition(
                        "FLOW", "GT", maxFlow, null,
                        "LAST", 30, 1, "m3/h")));
        DetectionRuleRepository rules = mock(DetectionRuleRepository.class);
        return evaluator(entity, rules);
    }

    private static DynamicDetectionRule evaluator(DetectionRuleEntity entity) {
        DetectionRuleRepository rules = mock(DetectionRuleRepository.class);
        return evaluator(entity, rules);
    }

    private static DynamicDetectionRule evaluator(
            DetectionRuleEntity entity,
            DetectionRuleRepository rules) {
        JsonMapper mapper = JsonMapper.builder().build();
        when(rules.findAllByOrderByRuleIdAsc()).thenReturn(List.of(entity));
        DetectionRuleCache cache = new DetectionRuleCache(rules, mapper);
        cache.refresh();

        DetectionRuleStateRepository states =
                mock(DetectionRuleStateRepository.class);
        Map<String, DetectionRuleStateEntity> stateByZone = new HashMap<>();
        when(states.findByRuleIdAndZoneId(anyString(), anyInt()))
                .thenAnswer(invocation -> Optional.ofNullable(
                        stateByZone.get(invocation.getArgument(1).toString())));
        when(states.save(any(DetectionRuleStateEntity.class)))
                .thenAnswer(invocation -> {
                    DetectionRuleStateEntity state = invocation.getArgument(0);
                    stateByZone.put(state.zoneId.toString(), state);
                    return state;
                });
        return new DynamicDetectionRule(
                cache,
                states,
                mapper,
                Clock.fixed(START, ZoneOffset.UTC),
                mock(ThresholdCache.class));
    }

    private static DetectionRuleEntity simpleRule(
            String anomalyType,
            String metric,
            String operator,
            Double value,
            String state,
            String unit) {
        DetectionRuleEntity entity = new DetectionRuleEntity();
        entity.ruleId = RULE_ID;
        entity.version = 1;
        entity.name = "calibration";
        entity.anomalyType = anomalyType;
        entity.conditionOperator = "AND";
        entity.persistenceSeconds = 0;
        entity.maxConditionSkewSeconds = 30;
        entity.severity = "HIGH";
        entity.enabled = true;
        entity.conditionsJson = JsonMapper.builder().build().writeValueAsString(List.of(
                new DetectionRuleCondition(
                        metric, operator, value, state, "LAST", 30, 1, unit)));
        return entity;
    }

    private static List<Scenario> readScenarios() throws IOException {
        var resource = DetectionCalibrationTest.class
                .getResourceAsStream("/calibration-scenarios.csv");
        if (resource == null) {
            throw new IllegalStateException("Calibration dataset is missing");
        }
        Map<String, List<SensorReading>> readings = new LinkedHashMap<>();
        Map<String, Boolean> expected = new HashMap<>();
        try (var lines = new java.io.BufferedReader(
                new java.io.InputStreamReader(resource))) {
            lines.lines().skip(1).forEach(line -> {
                String[] columns = line.split(",", -1);
                String scenario = columns[0];
                boolean expectedAnomaly = Boolean.parseBoolean(columns[1]);
                int zoneId = Integer.parseInt(columns[2]);
                long seconds = Long.parseLong(columns[3]);
                String type = columns[4];
                Double value = columns[5].isBlank()
                        ? null : Double.parseDouble(columns[5]);
                String state = columns[6].isBlank() ? null : columns[6];
                String unit = columns[7].isBlank() ? null : columns[7];
                expected.put(scenario, expectedAnomaly);
                readings.computeIfAbsent(scenario, ignored -> new ArrayList<>())
                        .add(new SensorReading(
                                "1", zoneId, zoneId, type, value, unit, state,
                                START.plusSeconds(seconds)));
            });
        }
        return readings.entrySet().stream()
                .map(entry -> new Scenario(
                        entry.getKey(), expected.get(entry.getKey()), entry.getValue()))
                .toList();
    }

    private record Scenario(
            String name,
            boolean expectedAnomaly,
            List<SensorReading> readings) {}

    private record CalibrationResult(
            double minPressure,
            double maxFlow,
            int persistenceSeconds,
            int falsePositives,
            int missedDetections,
            double averageDelaySeconds) {}

    private static final class ZoneMetrics {
        private int scenarios;
        private int falsePositives;
        private int missedDetections;
        private int detectedScenarios;
        private double delaySeconds;
    }
}
