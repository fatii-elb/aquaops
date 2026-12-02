package ma.aquaops.detection.rules.dynamic;

public record DetectionRuleCondition(
        String metric,
        String operator,
        Double value,
        String state,
        String aggregation,
        Integer windowSeconds,
        Integer minimumSamples,
        String unit,
        Integer persistenceSeconds) {

    public DetectionRuleCondition(
            String metric,
            String operator,
            Double value,
            String state,
            String aggregation,
            Integer windowSeconds,
            Integer minimumSamples,
            String unit) {
        this(metric, operator, value, state, aggregation,
                windowSeconds, minimumSamples, unit, null);
    }

    public int effectiveWindowSeconds() {
        return windowSeconds == null ? 1 : windowSeconds;
    }

    public int effectiveMinimumSamples() {
        return minimumSamples == null ? 1 : minimumSamples;
    }

    public String effectiveAggregation() {
        return aggregation == null ? "LAST" : aggregation;
    }

    public int effectivePersistenceSeconds() {
        return persistenceSeconds == null ? 0 : persistenceSeconds;
    }

}
