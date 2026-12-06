package ma.aquaops.detection.rules;

import ma.aquaops.detection.model.Anomaly;
import ma.aquaops.detection.model.SensorReading;

import java.util.List;
import java.util.Set;

public interface Rule {
    List<Anomaly> evaluate(SensorReading reading);

    default Set<String> anomalyTypes() {
        return Set.of();
    }

    default boolean managesItsOwnDeduplication() {
        return false;
    }
}
