package ma.aquaops.telemetry.stats;

import java.time.Instant;

/** T-10 : derniere mesure connue d'un capteur (value nul pour PUMP_STATE, pumpState nul sinon). */
public record LatestReading(long sensorId, long zoneId, String type, Double value, String unit, String pumpState,
                            Instant measuredAt) {
}
