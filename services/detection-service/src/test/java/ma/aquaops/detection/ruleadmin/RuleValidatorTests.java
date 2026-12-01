package ma.aquaops.detection.ruleadmin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import ma.aquaops.detection.threshold.FieldError;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Schema, bornes de surete et coherence, par type de regle (bornes : valeurs d'amorcage de RuleBootstrap). */
@SpringBootTest
class RuleValidatorTests {

    @Autowired RuleValidator validator;

    private static RuleSettings.Condition cond(String q, String cmp, Double v, String agg, Long w) {
        return new RuleSettings.Condition(q, cmp, v, agg, w);
    }

    private static RuleSettings settings(String op, List<RuleSettings.Condition> c, Long window, Long persistence) {
        return new RuleSettings(op, c, window, persistence, null, null, null, null, null);
    }

    private List<FieldError> check(RuleType t, RuleSettings s) {
        return validator.validate(t, "Regle", null, "HIGH", s);
    }

    private static boolean has(List<FieldError> errors, String field) {
        return errors.stream().anyMatch(e -> e.field().equals(field));
    }

    @Test
    void seuilValideAccepte() {
        assertTrue(check(RuleType.THRESHOLD, settings(null, List.of(cond("LEVEL", "LT", 3.0, "LAST", null)), null, 5L)).isEmpty());
    }

    @Test
    void seuilExigeUneSeuleConditionEtUnePersistance() {
        List<FieldError> e = check(RuleType.THRESHOLD, settings(null, List.of(), null, null));
        assertTrue(has(e, "settings.conditions"));
        assertTrue(has(e, "settings.persistenceSeconds"));
    }

    @Test
    void valeurHorsBornesEtGrandeurInconnueRefusees() {
        List<FieldError> e = check(RuleType.THRESHOLD, settings(null, List.of(cond("PRESSURE", "LT", 99.0, "AVG", null)), null, 5L));
        assertTrue(has(e, "settings.conditions[0].value"));
        e = check(RuleType.THRESHOLD, settings(null, List.of(cond("TEMPERATURE", "LT", 1.0, "AVG", null)), null, 5L));
        assertTrue(has(e, "settings.conditions[0].quantity"));
        e = check(RuleType.THRESHOLD, settings(null, List.of(cond("LEVEL", "<", null, "MEDIAN", null)), null, 5L));
        assertTrue(has(e, "settings.conditions[0].comparator"));
        assertTrue(has(e, "settings.conditions[0].value"));
        assertTrue(has(e, "settings.conditions[0].aggregate"));
    }

    @Test
    void valeurNonFinieRefusee() {
        assertTrue(has(check(RuleType.THRESHOLD, settings(null, List.of(cond("LEVEL", "LT", Double.NaN, "AVG", null)), null, 5L)),
                "settings.conditions[0].value"));
    }

    @Test
    void multicritereExigeDeuxConditionsUnOperateurEtDesFenetres() {
        List<FieldError> e = check(RuleType.MULTI_CRITERIA,
                settings(null, List.of(cond("PRESSURE", "LT", 2.0, "MAX", null)), null, 10L));
        assertTrue(has(e, "settings.conditions"));
        assertTrue(has(e, "settings.operator"));
        assertTrue(has(e, "settings.conditions[0].windowSeconds"));
        assertTrue(check(RuleType.MULTI_CRITERIA, settings("AND", List.of(
                cond("PRESSURE", "LT", 2.0, "MAX", 10L), cond("FLOW", "GT", 40.0, "LAST", 10L)), 10L, 10L)).isEmpty());
    }

    @Test
    void persistanceNePeutDepasserLaFenetre() {
        List<FieldError> e = check(RuleType.THRESHOLD, settings(null, List.of(cond("LEVEL", "LT", 3.0, "LAST", null)), 10L, 20L));
        assertTrue(has(e, "settings.persistenceSeconds"));
    }

    @Test
    void dureesBornees() {
        List<FieldError> e = check(RuleType.THRESHOLD, settings(null, List.of(cond("LEVEL", "LT", 3.0, "LAST", null)), null, 99_999_999L));
        assertTrue(has(e, "settings.persistenceSeconds"));
        e = check(RuleType.THRESHOLD, settings(null, List.of(cond("LEVEL", "LT", 3.0, "LAST", null)), null, 0L));
        assertTrue(has(e, "settings.persistenceSeconds"), "sous la persistance minimale de surete");
    }

    @Test
    void silenceEtEtatDActif() {
        assertTrue(has(check(RuleType.SILENCE, settings(null, null, null, null)), "settings.silenceSeconds"));
        assertTrue(check(RuleType.SILENCE, new RuleSettings(null, null, null, null, null, null, null, 30L, null)).isEmpty());
        assertTrue(has(check(RuleType.ASSET_STATE, settings(null, null, null, 0L)), "settings.assetState"));
        assertTrue(check(RuleType.ASSET_STATE, new RuleSettings(null, null, null, 0L, null, null, null, null, "FAULT")).isEmpty());
    }

    @Test
    void variationEtLigneDeBase() {
        assertTrue(check(RuleType.VARIATION, settings(null, List.of(cond("PRESSURE", "LT", -3.0, "AVG", null)), 60L, null)).isEmpty());
        assertTrue(has(check(RuleType.VARIATION, settings(null, List.of(cond("PRESSURE", "LT", -3.0, "AVG", null)), null, null)),
                "settings.windowSeconds"));
        assertTrue(has(check(RuleType.BASELINE_DEVIATION, settings(null, List.of(cond("FLOW", "GT", 50.0, "AVG", null)), 600L, 10L)),
                "settings.conditions[0].value"));
        assertTrue(check(RuleType.BASELINE_DEVIATION, settings(null, List.of(cond("FLOW", "GT", 3.0, "AVG", null)), 600L, 10L)).isEmpty());
    }

    @Test
    void identiteEtHysteresis() {
        List<FieldError> e = validator.validate(RuleType.SILENCE, " ", "d".repeat(1001), "URGENT",
                new RuleSettings(null, null, null, null, null, 80.0, 0, 30L, null));
        assertTrue(has(e, "name"));
        assertTrue(has(e, "description"));
        assertTrue(has(e, "severity"));
        assertTrue(has(e, "settings.hysteresisPercent"));
        assertTrue(has(e, "settings.minSensors"));
        assertEquals(1, validator.validate(null, "n", null, "LOW", null).stream().filter(x -> x.field().equals("type")).count());
    }
}
