package ma.aquaops.detection.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import ma.aquaops.detection.anomaly.Severity;
import ma.aquaops.detection.model.Anomaly;
import ma.aquaops.detection.model.SensorReading;
import ma.aquaops.detection.rules.WaterQualityRule;
import ma.aquaops.detection.rules.WaterQualityRule.Bounds;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Qualite de l'eau (pH, turbidite, chlore) dans le moteur : seuils, deduplication, retour a la normale. */
class WaterQualityEngineTest {

    private static final Instant T0 = Instant.parse("2026-12-16T10:00:00Z");

    private final List<String> recovered = new ArrayList<>();
    private DetectionEngine engine;

    @BeforeEach
    void setUp() {
        WaterQualityRule rule = new WaterQualityRule(new Bounds(6.5, 8.5), new Bounds(null, 0.5),
                new Bounds(0.2, 1.0), Clock.systemUTC());
        engine = new DetectionEngine(List.of(rule));
        engine.setRecoveryListener(new AnomalyRecoveryListener() {
            @Override
            public void onRecovered(int zoneId, String type) {
                recovered.add(zoneId + ":" + type);
            }
        });
    }

    private SensorReading reading(String type, double value, int secondsAfterT0) {
        return new SensorReading("1", 9, 1, type, value, null, null, T0.plusSeconds(secondsAfterT0));
    }

    @Test
    void desValeursNormalesNeDonnentAucuneAnomalie() {
        assertTrue(engine.process(reading("PH", 7.2, 0)).isEmpty());
        assertTrue(engine.process(reading("TURBIDITY", 0.3, 0)).isEmpty());
        assertTrue(engine.process(reading("CHLORINE", 0.5, 0)).isEmpty());
        assertTrue(engine.process(reading("TURBIDITY", 0.5, 1)).isEmpty(), "seuil inclus");
    }

    @Test
    void uneTurbiditeTropHauteDonneUneSeuleAnomalieAvecSaPreuve() {
        List<Anomaly> first = engine.process(reading("TURBIDITY", 0.9, 0));
        assertEquals(1, first.size());
        assertEquals("WATER_QUALITY", first.get(0).type());
        assertEquals("TURBIDITY", first.get(0).evidence().get("metric"));
        assertEquals(0.5, first.get(0).evidence().get("max"));
        assertTrue(engine.process(reading("TURBIDITY", 0.9, 1)).isEmpty());
        assertTrue(engine.process(reading("PH", 9.1, 2)).isEmpty(), "une seule anomalie ouverte par zone");
        assertEquals(Severity.HIGH, Severity.forType("WATER_QUALITY"));
    }

    @Test
    void leRetourALaNormaleAttendQueToutesLesMesuresSoientBonnes() {
        assertEquals(1, engine.process(reading("TURBIDITY", 0.9, 0)).size());
        engine.process(reading("CHLORINE", 0.1, 1));
        engine.process(reading("TURBIDITY", 0.3, 2));
        assertTrue(recovered.isEmpty(), "le chlore est encore trop bas");
        engine.process(reading("CHLORINE", 0.5, 3));
        assertEquals(List.of("1:WATER_QUALITY"), recovered);
        assertEquals(1, engine.process(reading("PH", 5.9, 4)).size());
    }

    @Test
    void ignoreLesAutresTypesDeMesure() {
        assertTrue(engine.process(reading("PRESSURE", 0.1, 0)).isEmpty());
        assertTrue(recovered.isEmpty());
    }
}
