package ma.aquaops.detection.ruleadmin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import ma.aquaops.detection.ruleadmin.RuleAdminService.Actor;
import ma.aquaops.detection.ruleadmin.RuleDtos.UpdateBody;
import ma.aquaops.detection.rules.dynamic.DetectionRuleCondition;
import ma.aquaops.detection.rules.dynamic.DetectionRuleEntity;
import ma.aquaops.detection.rules.dynamic.DetectionRuleRepository;
import ma.aquaops.detection.threshold.FieldError;
import ma.aquaops.detection.threshold.ZoneThresholds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Les regles creees a l'amorcage par l'API de gestion (RuleBootstrap) doivent etre celles que le moteur evalue
 * (DetectionRuleBootstrap) : sinon l'ecran montre une regle qui ne tourne pas, et la premiere modification d'une
 * valeur changerait aussi, sans que personne l'ait voulu, la forme de la regle du moteur.
 *
 * <p>Les tests sont annules a la fin ; zones 7301 a 7399 : propres a ce test.
 */
@SpringBootTest(properties = {
        // Contexte a part : le cache et le balayage de synchronisation ne s'intercalent pas pendant un test.
        "detection.rules.sync-initial-ms=3600000",
        "detection.rules.refresh-ms=3600000",
        "detection.test.context=seed-alignment"
})
@Transactional
class SeedAlignmentTests {

    private static final String LEAK_ID = "c0a80123-4567-489a-8abc-1234567890ab";
    private static final String LOW_LEVEL_ID = "c0a80123-4567-489a-8abc-1234567890ac";
    private static final String PUMP_ID = "c0a80123-4567-489a-8abc-1234567890ad";
    private static final Actor ADMIN = new Actor("adm-align", "administrateur", true);

    @Autowired RuleAdminService service;
    @Autowired RuleAdminRuleRepository adminRules;
    @Autowired DetectionRuleRepository engineRules;
    @Autowired EngineRuleSync sync;
    @Autowired RuleValidator validator;
    @Autowired JsonMapper json;

    /* ------------------- le modele de l'API = la regle du moteur ------------------- */

    @Test
    void leakTemplateIsTheRuleTheEngineEvaluates() {
        assertSameRule(LEAK_ID, "LEAK_PROBABLE", false);
    }

    @Test
    void pumpTemplateIsTheRuleTheEngineEvaluates() {
        assertSameRule(PUMP_ID, "PUMP_FAULT", false);
    }

    /**
     * Seul ecart connu et assume : la borne de surete de l'API impose au moins 1 s de persistance a une regle de
     * seuil, le moteur n'en met pas. Tout autre ecart fait echouer ce test ; si l'ecart change, le test aussi.
     */
    @Test
    void lowLevelTemplateDiffersFromTheEngineOnlyByItsMinimumPersistence() {
        assertSameRule(LOW_LEVEL_ID, "LOW_LEVEL", true);
        assertEquals(1, apiProjection("LOW_LEVEL").persistenceSeconds(), "persistance minimale de l'API");
        assertEquals(0, engineRules.findById(LOW_LEVEL_ID).orElseThrow().persistenceSeconds, "persistance du moteur");
    }

    /**
     * Le but de l'alignement : modifier une seule valeur dans l'ecran, puis recopier vers le moteur, ne change que
     * cette valeur dans la regle du moteur (fenetre, persistance par condition, mesures minimales, agregat...).
     */
    @Test
    void editingOnePressureThresholdChangesNothingElseInTheEngineRule() {
        DetectionRuleEntity row = engineRules.findById(LEAK_ID).orElseThrow();
        List<DetectionRuleCondition> conditionsBefore = conditionsOf(row);
        int versionBefore = row.version;
        int persistenceBefore = row.persistenceSeconds;
        int cooldownBefore = row.cooldownSeconds;
        double hysteresisBefore = row.hysteresisPercent;
        int minSensorsBefore = row.minSensors;
        int skewBefore = row.maxConditionSkewSeconds;
        String operatorBefore = row.conditionOperator;
        String severityBefore = row.severity;
        String nameBefore = row.name;

        DetectionRule leak = service.findTemplate("LEAK_PROBABLE");
        RuleSettings s = json.readValue(leak.settingsJson, RuleSettings.class);
        RuleSettings.Condition pressure = s.conditions().get(0);
        double newThreshold = pressure.value() + 0.5;
        List<RuleSettings.Condition> edited = new ArrayList<>(s.conditions());
        edited.set(0, new RuleSettings.Condition(pressure.quantity(), pressure.comparator(), newThreshold,
                pressure.aggregate(), pressure.windowSeconds(), pressure.persistenceSeconds(),
                pressure.minimumSamples()));
        RuleSettings changed = new RuleSettings(s.operator(), edited, s.windowSeconds(), s.persistenceSeconds(),
                s.cooldownSeconds(), s.hysteresisPercent(), s.minSensors(), s.silenceSeconds(), s.assetState());
        service.update(leak.id, new UpdateBody(leak.name, leak.description, leak.severity, changed, leak.revision,
                "Seuil de pression releve"), ADMIN);

        sync.syncAll();

        DetectionRuleEntity after = engineRules.findById(LEAK_ID).orElseThrow();
        List<DetectionRuleCondition> conditionsAfter = conditionsOf(after);
        assertEquals(versionBefore + 1, after.version);
        DetectionRuleCondition p = conditionsBefore.get(0);
        assertEquals(new DetectionRuleCondition(p.metric(), p.operator(), newThreshold, p.state(), p.aggregation(),
                p.windowSeconds(), p.minimumSamples(), p.unit(), p.persistenceSeconds()), conditionsAfter.get(0));
        assertEquals(conditionsBefore.get(1), conditionsAfter.get(1));
        assertEquals(persistenceBefore, after.persistenceSeconds);
        assertEquals(cooldownBefore, after.cooldownSeconds);
        assertEquals(hysteresisBefore, after.hysteresisPercent);
        assertEquals(minSensorsBefore, after.minSensors);
        assertEquals(skewBefore, after.maxConditionSkewSeconds);
        assertEquals(operatorBefore, after.conditionOperator);
        assertEquals(severityBefore, after.severity);
        assertEquals(nameBefore, after.name);
    }

    /* ----------------- nouveaux champs d'une condition ----------------- */

    @Test
    void conditionPersistenceAndMinimumSamplesReachTheEngineRule() {
        RuleSettings settings = new RuleSettings("AND", List.of(
                new RuleSettings.Condition("PRESSURE", "LT", 2.0, "LAST", 30L, 7L, 3),
                new RuleSettings.Condition("FLOW", "GT", 40.0, "LAST", 30L)),
                30L, 0L, null, null, null, null, null);
        RuleSnapshot snapshot = new RuleSnapshot("LEAK_PROBABLE", "Fuite probable", "d", RuleType.MULTI_CRITERIA,
                null, "CRITICAL", true, settings);

        List<DetectionRuleCondition> conditions = EngineRuleMapper.project(snapshot).orElseThrow().conditions();

        assertEquals(7, conditions.get(0).persistenceSeconds());
        assertEquals(3, conditions.get(0).minimumSamples());
        assertEquals(null, conditions.get(1).persistenceSeconds());
        assertEquals(1, conditions.get(1).minimumSamples());
    }

    @Test
    void validatorChecksTheNewFieldsAndCountsConditionPersistenceForTheSafetyFloor() {
        RuleSettings badSamples = new RuleSettings("AND", List.of(
                new RuleSettings.Condition("PRESSURE", "LT", 2.0, "LAST", 30L, -1L, 0),
                new RuleSettings.Condition("FLOW", "GT", 40.0, "LAST", 30L)),
                30L, 0L, null, null, null, null, null);
        List<FieldError> errors = validator.validate(RuleType.MULTI_CRITERIA, "Fuite", null, "CRITICAL", badSamples);
        assertTrue(has(errors, "settings.conditions[0].persistenceSeconds"), errors.toString());
        assertTrue(has(errors, "settings.conditions[0].minimumSamples"), errors.toString());

        RuleSettings withoutAnyPersistence = new RuleSettings("AND", List.of(
                new RuleSettings.Condition("PRESSURE", "LT", 2.0, "LAST", 30L),
                new RuleSettings.Condition("FLOW", "GT", 40.0, "LAST", 30L)),
                30L, 0L, null, null, null, null, null);
        assertTrue(has(validator.validate(RuleType.MULTI_CRITERIA, "Fuite", null, "CRITICAL", withoutAnyPersistence),
                "settings.persistenceSeconds"));

        RuleSettings persistenceOnTheCondition = new RuleSettings("AND", List.of(
                new RuleSettings.Condition("PRESSURE", "LT", 2.0, "LAST", 30L, 10L, 2),
                new RuleSettings.Condition("FLOW", "GT", 40.0, "LAST", 30L)),
                30L, 0L, null, null, null, null, null);
        assertTrue(validator.validate(RuleType.MULTI_CRITERIA, "Fuite", null, "CRITICAL", persistenceOnTheCondition)
                .isEmpty());
    }

    /* ---------------- realignement des modeles deja en base ---------------- */

    @Test
    void alignUntouchedTemplateRewritesOnlyRulesNobodyEdited() {
        ZoneThresholds defaults = new ZoneThresholds(2.0, 40.0, 10, 10, 2.0);
        RuleSnapshot wanted = RuleBootstrap.templates(defaults, 7301).stream()
                .filter(r -> r.code().equals("LEAK_PROBABLE")).findFirst().orElseThrow();
        RuleSnapshot oldShape = new RuleSnapshot("LEAK_PROBABLE", "Fuite probable", "ancien amorcage",
                RuleType.MULTI_CRITERIA, 7301, "CRITICAL", true, new RuleSettings("AND", List.of(
                        new RuleSettings.Condition("PRESSURE", "LT", 2.0, "MAX", 10L),
                        new RuleSettings.Condition("FLOW", "GT", 40.0, "LAST", 10L)),
                        10L, 10L, null, null, null, null, null));
        assertTrue(service.seed(oldShape, "ancien amorcage"));

        assertTrue(service.alignUntouchedTemplate(wanted, "Alignement"));
        DetectionRule rule = adminRules.findByCodeAndScopeKey("LEAK_PROBABLE", "zone:7301").orElseThrow();
        assertEquals(2, rule.revision);
        assertEquals("system", rule.updatedBy);
        assertEquals(wanted.settings(), json.readValue(rule.settingsJson, RuleSettings.class));
        assertFalse(service.alignUntouchedTemplate(wanted, "Alignement"), "deja identique : rien a faire");

        // Une personne modifie la regle : elle ne doit plus jamais etre realignee.
        RuleSettings s = wanted.settings();
        RuleSettings byHand = new RuleSettings(s.operator(), s.conditions(), s.windowSeconds(), 5L, s.cooldownSeconds(),
                s.hysteresisPercent(), s.minSensors(), s.silenceSeconds(), s.assetState());
        service.update(rule.id, new UpdateBody(rule.name, rule.description, rule.severity, byHand, rule.revision,
                "Reglage manuel"), ADMIN);
        assertFalse(service.alignUntouchedTemplate(wanted, "Alignement"));
        assertEquals(5L, json.readValue(
                adminRules.findByCodeAndScopeKey("LEAK_PROBABLE", "zone:7301").orElseThrow().settingsJson,
                RuleSettings.class).persistenceSeconds());
    }

    /* ------------------------------- outils ------------------------------- */

    private EngineRuleMapper.Projection apiProjection(String code) {
        DetectionRule t = service.findTemplate(code);
        assertNotNull(t, "modele par defaut absent : " + code);
        RuleSnapshot snapshot = new RuleSnapshot(t.code, t.name, t.description, t.type, t.zoneId, t.severity,
                t.enabled, json.readValue(t.settingsJson, RuleSettings.class));
        return EngineRuleMapper.project(snapshot)
                .orElseThrow(() -> new AssertionError("le moteur ne sait pas evaluer le modele " + code));
    }

    private List<DetectionRuleCondition> conditionsOf(DetectionRuleEntity row) {
        return List.of(json.readValue(row.conditionsJson, DetectionRuleCondition[].class));
    }

    /** Compare le modele de l'API, tel que le moteur le recevrait, a la regle que le moteur a creee lui-meme. */
    private void assertSameRule(String engineRuleId, String code, boolean ignorePersistence) {
        EngineRuleMapper.Projection api = apiProjection(code);
        DetectionRuleEntity engine = engineRules.findById(engineRuleId).orElseThrow();
        String what = code + " : ";
        assertEquals(engineRuleId, api.ruleId(), what + "identifiant");
        assertEquals(engine.name, api.name(), what + "nom");
        assertEquals(engine.anomalyType, api.anomalyType(), what + "type d'anomalie");
        assertEquals(engine.scopeZoneId, api.scopeZoneId(), what + "portee");
        assertEquals(engine.conditionOperator, api.conditionOperator(), what + "operateur");
        assertEquals(conditionsOf(engine), api.conditions(), what + "conditions");
        if (!ignorePersistence) {
            assertEquals(engine.persistenceSeconds, api.persistenceSeconds(), what + "persistance");
        }
        assertEquals(engine.cooldownSeconds, api.cooldownSeconds(), what + "refroidissement");
        assertEquals(engine.hysteresisPercent, api.hysteresisPercent(), what + "hysteresis");
        assertEquals(engine.minSensors, api.minSensors(), what + "quorum de capteurs");
        assertEquals(engine.maxConditionSkewSeconds, api.maxConditionSkewSeconds(), what + "ecart entre conditions");
        assertEquals(engine.severity, api.severity(), what + "criticite");
        assertEquals(engine.enabled, api.enabled(), what + "activation");
    }

    private static boolean has(List<FieldError> errors, String field) {
        return errors.stream().anyMatch(e -> e.field().equals(field));
    }
}
