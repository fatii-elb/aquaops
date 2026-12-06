package ma.aquaops.simulator.scenario;

import java.time.Duration;

/**
 * Qualite de l'eau degradee : apres 5 s, la turbidite monte au-dessus du seuil (0.5 NTU par defaut dans
 * detection-service) et le chlore residuel baisse. Le reste est normal.
 */
public class WaterQualityProfile implements ScenarioProfile {

    public static final Duration DEBUT = Duration.ofSeconds(5);
    public static final double TURBIDITE_HAUTE = 0.9;
    public static final double CHLORE_BAS = 0.1;

    @Override
    public String name() {
        return "qualite";
    }

    @Override
    public Duration duration() {
        return Duration.ofMinutes(2);
    }

    @Override
    public Sample sampleAt(ReadingType type, Duration elapsed) {
        if (elapsed.compareTo(DEBUT) >= 0) {
            if (type == ReadingType.TURBIDITY) {
                return Sample.value(TURBIDITE_HAUTE);
            }
            if (type == ReadingType.CHLORINE) {
                return Sample.value(CHLORE_BAS);
            }
        }
        return NormalProfile.normal(type);
    }
}
