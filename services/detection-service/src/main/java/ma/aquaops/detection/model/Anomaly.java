package ma.aquaops.detection.model;

import java.time.Instant;
import java.util.Map;

public record Anomaly(
        String eventVersion,
        String anomalyId,
        String type,
        Integer zoneId,
        Integer sensorId,
        Instant measuredAt,
        Instant detectedAt,
        String ruleId,
        Integer ruleVersion,
        String severity,
        Map<String, Object> evidence
) {
    public Anomaly(
            String eventVersion,
            String anomalyId,
            String type,
            Integer zoneId,
            Integer sensorId,
            Instant measuredAt,
            Instant detectedAt) {
        this(eventVersion, anomalyId, type, zoneId, sensorId, measuredAt,
                detectedAt, null, null, null, Map.of());
    }

    public Anomaly {
        evidence = evidence == null ? Map.of() : Map.copyOf(evidence);
    }
}
