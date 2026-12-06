package ma.aquaops.detection.rules;

import ma.aquaops.detection.model.Anomaly;
import ma.aquaops.detection.model.SensorReading;

import java.time.Clock;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Qualite de l'eau : une mesure PH, TURBIDITY ou CHLORINE hors de ses bornes cree une anomalie WATER_QUALITY
 * pour la zone (une seule ouverte par zone, deduplication du moteur). L'anomalie se termine quand toutes les
 * mesures de qualite connues de la zone sont revenues dans leurs bornes.
 *
 * Bornes par defaut (configurables, detection.water-quality.*) : pH 6.5 a 8.5, turbidite au plus 0.5 NTU,
 * chlore libre residuel 0.2 a 1.0 mg/L. Valeurs indicatives, a valider par le PO.
 */
public class WaterQualityRule implements Rule {

    public static final String TYPE = "WATER_QUALITY";

    /** Bornes d'une mesure de qualite (min ou max null : pas de borne de ce cote). */
    public record Bounds(Double min, Double max) {
        boolean contains(double v) {
            return (min == null || v >= min) && (max == null || v <= max);
        }
    }

    private final Map<String, Bounds> bounds;
    private final Clock clock;
    /** Par zone : mesures de qualite actuellement hors bornes (PH, TURBIDITY, CHLORINE). */
    private final Map<Integer, Map<String, Boolean>> outOfRange = new HashMap<>();

    public WaterQualityRule(Bounds ph, Bounds turbidity, Bounds chlorine, Clock clock) {
        this.bounds = Map.of("PH", ph, "TURBIDITY", turbidity, "CHLORINE", chlorine);
        this.clock = clock;
    }

    @Override
    public synchronized List<Anomaly> evaluate(SensorReading reading) {
        if (!isUsable(reading)) {
            return List.of();
        }
        Bounds b = bounds.get(reading.type());
        boolean bad = !b.contains(reading.value());
        outOfRange.computeIfAbsent(reading.zoneId(), z -> new HashMap<>()).put(reading.type(), bad);
        if (!bad) {
            return List.of();
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("metric", reading.type());
        evidence.put("value", reading.value());
        if (reading.unit() != null) {
            evidence.put("unit", reading.unit());
        }
        if (b.min() != null) {
            evidence.put("min", b.min());
        }
        if (b.max() != null) {
            evidence.put("max", b.max());
        }
        return List.of(new Anomaly("1", UUID.randomUUID().toString(), TYPE, reading.zoneId(), reading.sensorId(),
                reading.measuredAt(), clock.instant(), null, null, null, evidence));
    }

    @Override
    public Set<String> anomalyTypes() {
        return Set.of(TYPE);
    }

    /** Vrai quand la mesure est de qualite et que plus aucune mesure de qualite de sa zone n'est hors bornes. */
    public synchronized boolean confirmsRecovery(SensorReading reading) {
        if (!isUsable(reading)) {
            return false;
        }
        Map<String, Boolean> zone = outOfRange.get(reading.zoneId());
        return zone != null && !zone.containsValue(Boolean.TRUE);
    }

    private boolean isUsable(SensorReading reading) {
        return reading != null
                && bounds.containsKey(reading.type())
                && reading.zoneId() != null
                && reading.measuredAt() != null
                && reading.value() != null
                && Double.isFinite(reading.value());
    }
}
