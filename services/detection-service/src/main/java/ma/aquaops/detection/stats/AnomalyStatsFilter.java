package ma.aquaops.detection.stats;

import java.time.Instant;
import ma.aquaops.detection.anomaly.Severity;

/** Filtres du Dashboard (tous facultatifs). La periode porte sur la date de detection. */
public record AnomalyStatsFilter(Integer zoneId, String type, Severity severity, Instant from, Instant to) {
}
