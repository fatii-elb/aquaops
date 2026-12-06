package ma.aquaops.detection.ruleadmin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import ma.aquaops.detection.ruleadmin.RuleAdminService.Actor;
import ma.aquaops.detection.ruleadmin.RuleDtos.CreateOverrideBody;
import ma.aquaops.detection.ruleadmin.RuleDtos.EnabledBody;
import ma.aquaops.detection.ruleadmin.RuleDtos.RuleView;
import ma.aquaops.detection.ruleadmin.RuleDtos.UpdateBody;
import ma.aquaops.detection.rules.dynamic.DetectionRuleCache;
import ma.aquaops.detection.rules.dynamic.DetectionRuleDefinition;
import ma.aquaops.detection.rules.dynamic.DetectionRuleEntity;
import ma.aquaops.detection.rules.dynamic.DetectionRuleRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Les regles modifiees par l'API arrivent dans detection_rule, la table que lit le moteur. Les tests sont annules a la
 * fin (aucune donnee ne reste) et appellent syncAll() eux-memes : l'ecouteur de transaction ne se declenche qu'au
 * commit, que ces tests n'atteignent pas. Zones 7201 a 7299 : propres a ce test.
 */
@SpringBootTest(properties = {
        // Contexte a part (proprietes differentes) : le cache de regles modifie ici ne fuit pas vers les autres tests,
        // et ni le balayage ni le rechargement automatique ne s'intercalent pendant un test.
        "detection.rules.sync-initial-ms=3600000",
        "detection.rules.refresh-ms=3600000"
})
@Transactional
class EngineRuleSyncTests {

    private static final String LOW_LEVEL_DEFAULT_ID = "c0a80123-4567-489a-8abc-1234567890ac";
    private static final Actor ADMIN = new Actor("adm1", "administrateur", true);

    @Autowired RuleAdminService service;
    @Autowired RuleAdminRuleRepository adminRules;
    @Autowired DetectionRuleRepository engineRules;
    @Autowired DetectionRuleCache cache;
    @Autowired EngineRuleSync sync;

    private DetectionRule template(String code) {
        return adminRules.findByCodeAndScopeKey(code, DetectionRule.DEFAULT_SCOPE).orElseThrow();
    }

    private static RuleSettings level(double threshold) {
        return new RuleSettings(null, List.of(new RuleSettings.Condition("LEVEL", "LT", threshold, "LAST", null)),
                null, 1L, null, null, null, null, null);
    }

    @Test
    void zoneOverrideCreatedByTheApiIsUsedByTheEngineForThatZoneOnly() {
        DetectionRule source = template("LOW_LEVEL");
        RuleView created = service.createOverride(new CreateOverrideBody(source.id, 7201, null, null, null, null,
                level(3.5), "Reservoir de la zone 7201 plus petit"), ADMIN);

        sync.syncAll();

        String ruleId = EngineRuleMapper.zoneRuleId("LOW_LEVEL", 7201);
        DetectionRuleEntity row = engineRules.findById(ruleId).orElseThrow();
        assertEquals("LOW_LEVEL", row.anomalyType);
        assertEquals(7201, row.scopeZoneId);
        assertEquals(1, row.version);
        assertTrue(row.enabled);
        assertTrue(row.conditionsJson.contains("3.5"), row.conditionsJson);
        assertEquals(created.name(), row.name);

        cache.refresh();
        DetectionRuleDefinition forZone = definitionFor(7201, "LOW_LEVEL");
        assertEquals(ruleId, forZone.ruleId());
        assertEquals(3.5, forZone.conditions().get(0).value());

        DetectionRuleDefinition otherZone = definitionFor(7202, "LOW_LEVEL");
        assertEquals(LOW_LEVEL_DEFAULT_ID, otherZone.ruleId());
    }

    @Test
    void editingTheDefaultTemplateReplacesTheEngineDefaultRuleAndBumpsItsVersion() {
        DetectionRule source = template("LOW_LEVEL");
        int before = engineRules.findById(LOW_LEVEL_DEFAULT_ID).orElseThrow().version;

        service.update(source.id, new UpdateBody(source.name, source.description, source.severity, level(4.25),
                source.revision, "Seuil releve"), ADMIN);
        sync.syncAll();

        DetectionRuleEntity row = engineRules.findById(LOW_LEVEL_DEFAULT_ID).orElseThrow();
        assertEquals(before + 1, row.version);
        assertNull(row.scopeZoneId);
        assertTrue(row.conditionsJson.contains("4.25"), row.conditionsJson);

        cache.refresh();
        assertEquals(4.25, definitionFor(7203, "LOW_LEVEL").conditions().get(0).value());
    }

    @Test
    void disablingARuleDisablesItInTheEngine() {
        DetectionRule source = template("LOW_LEVEL");
        service.setEnabled(source.id, new EnabledBody(false, source.revision, "Maintenance du reservoir"), ADMIN);

        sync.syncAll();

        assertFalse(engineRules.findById(LOW_LEVEL_DEFAULT_ID).orElseThrow().enabled);
        cache.refresh();
        assertTrue(cache.forZone(7204).stream().noneMatch(d -> d.anomalyType().equals("LOW_LEVEL")));
    }

    @Test
    void syncIsIdempotentAndLeavesUnchangedRulesAlone() {
        DetectionRule source = template("LOW_LEVEL");
        service.createOverride(new CreateOverrideBody(source.id, 7205, null, null, null, null, level(3.0),
                "Test d'idempotence"), ADMIN);

        sync.syncAll();
        int first = engineRules.findById(EngineRuleMapper.zoneRuleId("LOW_LEVEL", 7205)).orElseThrow().version;
        sync.syncAll();
        sync.syncAll();

        assertEquals(first, engineRules.findById(EngineRuleMapper.zoneRuleId("LOW_LEVEL", 7205)).orElseThrow().version);
    }

    @Test
    void seededTemplatesAreNotCopiedOverTheEngineOwnRules() {
        DetectionRuleEntity before = engineRules.findById(LOW_LEVEL_DEFAULT_ID).orElseThrow();
        String conditionsBefore = before.conditionsJson;
        int versionBefore = before.version;

        sync.syncAll();

        DetectionRuleEntity after = engineRules.findById(LOW_LEVEL_DEFAULT_ID).orElseThrow();
        assertEquals(versionBefore, after.version);
        assertEquals(conditionsBefore, after.conditionsJson);
    }

    private DetectionRuleDefinition definitionFor(int zoneId, String anomalyType) {
        DetectionRuleDefinition definition = cache.forZone(zoneId).stream()
                .filter(d -> d.anomalyType().equals(anomalyType))
                .findFirst().orElse(null);
        assertNotNull(definition, "regle " + anomalyType + " absente pour la zone " + zoneId);
        return definition;
    }
}
