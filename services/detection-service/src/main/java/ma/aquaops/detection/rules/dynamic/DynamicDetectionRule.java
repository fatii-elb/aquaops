package ma.aquaops.detection.rules.dynamic;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ma.aquaops.detection.engine.AnomalyRecoveryListener;
import ma.aquaops.detection.model.Anomaly;
import ma.aquaops.detection.model.SensorReading;
import ma.aquaops.detection.rules.Rule;
import ma.aquaops.detection.threshold.ThresholdCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Component
public class DynamicDetectionRule implements Rule {

    private static final Logger log =
            LoggerFactory.getLogger(DynamicDetectionRule.class);

    private final DetectionRuleCache cache;
    private final DetectionRuleStateRepository stateRepository;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final ThresholdCache thresholds;
    private AnomalyRecoveryListener recoveryListener;

    public DynamicDetectionRule(
            DetectionRuleCache cache,
            DetectionRuleStateRepository stateRepository,
            JsonMapper jsonMapper,
            Clock clock,
            ThresholdCache thresholds) {
        this.cache = cache;
        this.stateRepository = stateRepository;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.thresholds = thresholds;
    }

    @Autowired(required = false)
    public void setRecoveryListener(AnomalyRecoveryListener listener) {
        this.recoveryListener = listener;
    }

    @Override
    @Transactional
    public synchronized List<Anomaly> evaluate(SensorReading reading) {
        if (reading == null || reading.zoneId() == null
                || reading.measuredAt() == null) {
            return List.of();
        }
        List<Anomaly> anomalies = new ArrayList<>();
        for (DetectionRuleDefinition definition : cache.forZone(reading.zoneId())) {
            if (definition.conditions().stream()
                    .noneMatch(condition -> condition.metric().equals(reading.type()))) {
                continue;
            }
            DetectionRuleStateEntity entity = stateRepository
                    .findByRuleIdAndZoneId(definition.ruleId(), reading.zoneId())
                    .orElseGet(() -> newState(definition, reading.zoneId()));
            RuleState state = readState(entity, definition);
            addReading(state, definition, reading);
            boolean satisfied = matches(definition, reading.zoneId(), state);
            if (satisfied) {
                if (!state.active && state.candidateSince == null) {
                    state.candidateSince = reading.measuredAt();
                }
                if (!state.active
                        && state.candidateSince != null
                        && Duration.between(state.candidateSince, reading.measuredAt())
                        .compareTo(Duration.ofSeconds(definition.persistenceSeconds())) >= 0) {
                    state.active = true;
                    state.status = "ACTIVE";
                    anomalies.add(toAnomaly(definition, reading, state));
                } else if (!state.active) {
                    state.status = "EN_ATTENTE";
                }
            } else {
                if (state.active && recoveryListener != null) {
                    recoveryListener.onRecovered(
                            reading.zoneId(), definition.anomalyType());
                }
                state.status = state.active ? "RETOUR" : "NORMAL";
                state.active = false;
                state.candidateSince = null;
            }
            entity.state = state.status;
            entity.stateJson = jsonMapper.writeValueAsString(state);
            entity.updatedAt = clock.instant();
            stateRepository.save(entity);
        }
        return List.copyOf(anomalies);
    }

    @Override
    public Set<String> anomalyTypes() {
        return cache.managedAnomalyTypes();
    }

    @Override
    public boolean managesItsOwnDeduplication() {
        return true;
    }

    private DetectionRuleStateEntity newState(
            DetectionRuleDefinition definition,
            Integer zoneId) {
        DetectionRuleStateEntity entity = new DetectionRuleStateEntity();
        entity.ruleId = definition.ruleId();
        entity.zoneId = zoneId;
        entity.state = "NORMAL";
        entity.stateJson = jsonMapper.writeValueAsString(new RuleState());
        entity.updatedAt = clock.instant();
        return entity;
    }

    private RuleState readState(
            DetectionRuleStateEntity entity,
            DetectionRuleDefinition definition) {
        try {
            RuleState state = jsonMapper.readValue(entity.stateJson, RuleState.class);
            if (state.version != definition.version()) {
                return new RuleState(definition.version());
            }
            return state;
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "Invalid persisted state for detection rule " + definition.ruleId(), e);
        }
    }

    private void addReading(
            RuleState state,
            DetectionRuleDefinition definition,
            SensorReading reading) {
        int maxWindow = definition.conditions().stream()
                .mapToInt(DetectionRuleCondition::effectiveWindowSeconds)
                .max()
                .orElse(1);
        for (DetectionRuleCondition condition : definition.conditions()) {
            if (!condition.metric().equals(reading.type())
                    || (condition.unit() != null && reading.unit() != null
                    && !condition.unit().equals(reading.unit()))) {
                continue;
            }
            if (!validMeasurement(condition, reading)) {
                continue;
            }
            List<Sample> samples = state.samples.computeIfAbsent(
                    condition.metric(), ignored -> new ArrayList<>());
            if (samples.isEmpty()
                    || reading.measuredAt().isAfter(
                    samples.get(samples.size() - 1).measuredAt)) {
                samples.add(new Sample(
                        reading.measuredAt(), reading.value(), reading.pumpState()));
            }
        }
        Instant latest = reading.measuredAt();
        Instant cutoff = latest.minusSeconds(maxWindow);
        state.samples.values().forEach(samples -> samples.removeIf(
                sample -> sample.measuredAt.isBefore(cutoff)));
    }

    private static boolean validMeasurement(
            DetectionRuleCondition condition,
            SensorReading reading) {
        if ("PUMP_STATE".equals(condition.metric())) {
            return "FAULT".equals(reading.pumpState())
                    || "NORMAL".equals(reading.pumpState());
        }
        return reading.value() != null && Double.isFinite(reading.value());
    }

    private boolean matches(
            DetectionRuleDefinition definition,
            Integer zoneId,
            RuleState state) {
        List<ConditionResult> results = definition.conditions().stream()
                .map(condition -> evaluateCondition(
                        definition, condition, zoneId, state))
                .toList();
        List<ConditionResult> matched = new ArrayList<>();
        for (int i = 0; i < results.size(); i++) {
            DetectionRuleCondition condition = definition.conditions().get(i);
            ConditionResult result = results.get(i);
            String key = Integer.toString(i);
            if (!result.matched()) {
                state.conditionSince.remove(key);
                continue;
            }
            state.conditionSince.put(key, result.trueSince());
            if (Duration.between(result.trueSince(), result.measuredAt())
                    .compareTo(Duration.ofSeconds(
                            condition.effectivePersistenceSeconds())) >= 0) {
                matched.add(result);
            }
        }
        boolean combined = "OR".equals(definition.conditionOperator())
                ? !matched.isEmpty()
                : matched.size() == results.size();
        if (!combined || matched.isEmpty()) {
            return false;
        }
        Instant earliest = matched.stream()
                .map(ConditionResult::measuredAt)
                .min(Instant::compareTo)
                .orElseThrow();
        Instant latest = matched.stream()
                .map(ConditionResult::measuredAt)
                .max(Instant::compareTo)
                .orElseThrow();
        return Duration.between(earliest, latest)
                .compareTo(Duration.ofSeconds(
                        definition.maxConditionSkewSeconds())) <= 0;
    }

    private ConditionResult evaluateCondition(
            DetectionRuleDefinition definition,
            DetectionRuleCondition condition,
            Integer zoneId,
            RuleState state) {
        List<Sample> samples = state.samples.getOrDefault(condition.metric(), List.of());
        if (samples.isEmpty()) {
            return ConditionResult.NOT_MATCHED;
        }
        Instant latest = samples.get(samples.size() - 1).measuredAt;
        Instant cutoff = latest.minusSeconds(condition.effectiveWindowSeconds());
        List<Sample> window = samples.stream()
                .filter(sample -> !sample.measuredAt.isBefore(cutoff))
                .toList();
        if (window.size() < condition.effectiveMinimumSamples()) {
            return ConditionResult.NOT_MATCHED;
        }
        if ("PUMP_STATE".equals(condition.metric())) {
            Sample sample = window.get(window.size() - 1);
            boolean matched = "EQ".equals(condition.operator())
                    && condition.state().equals(sample.state);
            Instant trueSince = sample.measuredAt;
            if (matched) {
                for (int i = window.size() - 2; i >= 0; i--) {
                    if (!condition.state().equals(window.get(i).state)) {
                        break;
                    }
                    trueSince = window.get(i).measuredAt;
                }
            }
            return new ConditionResult(matched, sample.measuredAt, trueSince);
        }
        double value = aggregate(condition.effectiveAggregation(), window);
        double threshold = effectiveThreshold(
                definition, condition, zoneId);
        boolean matched = compare(condition.operator(), value, threshold);
        Instant trueSince = latest;
        if (matched && "LAST".equals(condition.effectiveAggregation())) {
            for (int i = window.size() - 2; i >= 0; i--) {
                if (!compare(condition.operator(),
                        window.get(i).value, threshold)) {
                    break;
                }
                trueSince = window.get(i).measuredAt;
            }
        }
        return new ConditionResult(matched, latest, trueSince);
    }

    private static boolean compare(String operator, double value, double threshold) {
        return switch (operator) {
            case "LT" -> value < threshold;
            case "LTE" -> value <= threshold;
            case "GT" -> value > threshold;
            case "GTE" -> value >= threshold;
            case "EQ" -> Double.compare(value, threshold) == 0;
            default -> false;
        };
    }

    private double effectiveThreshold(
            DetectionRuleDefinition definition,
            DetectionRuleCondition condition,
            Integer zoneId) {
        if (!thresholds.isCustom(zoneId)) {
            return condition.value();
        }
        return switch (definition.anomalyType() + ":" + condition.metric()) {
            case "LEAK_SUSPECTED:PRESSURE" ->
                    thresholds.forZone(zoneId).leakMinPressure();
            case "LEAK_SUSPECTED:FLOW" ->
                    thresholds.forZone(zoneId).leakMaxFlow();
            case "LOW_LEVEL:LEVEL" ->
                    thresholds.forZone(zoneId).tankMinLevel();
            default -> condition.value();
        };
    }

    private static double aggregate(String aggregation, List<Sample> samples) {
        return switch (aggregation) {
            case "AVG" -> samples.stream()
                    .mapToDouble(sample -> sample.value)
                    .average()
                    .orElseThrow();
            case "MIN" -> samples.stream()
                    .mapToDouble(sample -> sample.value)
                    .min()
                    .orElseThrow();
            case "MAX" -> samples.stream()
                    .mapToDouble(sample -> sample.value)
                    .max()
                    .orElseThrow();
            default -> samples.get(samples.size() - 1).value;
        };
    }

    private Anomaly toAnomaly(
            DetectionRuleDefinition definition,
            SensorReading reading,
            RuleState state) {
        Map<String, Object> evidence = new HashMap<>();
        state.samples.forEach((metric, samples) -> {
            if (!samples.isEmpty()) {
                Sample latest = samples.get(samples.size() - 1);
                evidence.put(metric, latest.value == null
                        ? latest.state : latest.value);
            }
        });
        return new Anomaly(
                "1",
                UUID.randomUUID().toString(),
                definition.anomalyType(),
                reading.zoneId(),
                reading.sensorId(),
                reading.measuredAt(),
                clock.instant(),
                definition.ruleId(),
                definition.version(),
                definition.severity(),
                evidence);
    }

    public static final class RuleState {
        public int version;
        public String status = "NORMAL";
        public boolean active;
        public Instant candidateSince;
        public Map<String, List<Sample>> samples = new HashMap<>();
        public Map<String, Instant> conditionSince = new HashMap<>();

        public RuleState() {}

        RuleState(int version) {
            this.version = version;
        }
    }

    public static final class Sample {
        public Instant measuredAt;
        public Double value;
        public String state;

        public Sample() {}

        Sample(Instant measuredAt, Double value, String state) {
            this.measuredAt = measuredAt;
            this.value = value;
            this.state = state;
        }
    }

    private record ConditionResult(
            boolean matched,
            Instant measuredAt,
            Instant trueSince) {
        private static final ConditionResult NOT_MATCHED =
                new ConditionResult(false, Instant.EPOCH, Instant.EPOCH);
    }
}
