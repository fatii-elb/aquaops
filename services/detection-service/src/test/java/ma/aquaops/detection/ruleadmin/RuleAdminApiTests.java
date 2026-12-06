package ma.aquaops.detection.ruleadmin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * API de gestion des regles : droits par role (4 roles), validation et bornes, verrou optimiste (409), versions
 * immuables, restauration, surcharge de zone et trace d'audit. Zones 7001 a 7099 : propres a ce test.
 * Les modeles par defaut sont crees au demarrage par RuleBootstrap.
 */
@SpringBootTest
@Transactional
@RecordApplicationEvents
class RuleAdminApiTests {

    private static final String RULES = "/api/detection/rules";

    @Autowired WebApplicationContext wac;
    @Autowired JsonMapper json;
    @Autowired DetectionRuleRepository rules;
    @Autowired DetectionRuleVersionRepository versions;
    @Autowired ApplicationEvents events;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
    }

    private RequestPostProcessor as(String role, String user) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role))
                .jwt(j -> j.claim("preferred_username", user));
    }

    private RequestPostProcessor sup() {
        return as("superviseur", "sup1");
    }

    private RequestPostProcessor admin() {
        return as("administrateur", "adm1");
    }

    private DetectionRule template(String code) {
        return rules.findByCodeAndScopeKey(code, DetectionRule.DEFAULT_SCOPE).orElseThrow();
    }

    private JsonNode body(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    /** Corps de modification : valeurs du modele, avec une persistance differente. */
    private String updateBody(DetectionRule rule, long persistence, int expectedVersion, String reason) throws Exception {
        RuleSettings s = json.readValue(rule.settingsJson, RuleSettings.class);
        RuleSettings changed = new RuleSettings(s.operator(), s.conditions(), s.windowSeconds(), persistence,
                s.cooldownSeconds(), s.hysteresisPercent(), s.minSensors(), s.silenceSeconds(), s.assetState());
        return json.writeValueAsString(new RuleDtos.UpdateBody(rule.name, rule.description, rule.severity, changed,
                expectedVersion, reason));
    }

    /** Persistance valide et differente de l'actuelle : juste sous la fenetre (le validateur refuse persistance > fenetre). */
    private long lowerPersistence(DetectionRule rule) throws Exception {
        RuleSettings s = json.readValue(rule.settingsJson, RuleSettings.class);
        return s.windowSeconds() - 1;
    }

    private String overrideBody(DetectionRule source, int zone) throws Exception {
        return json.writeValueAsString(new RuleDtos.CreateOverrideBody(source.id, zone, null, null, null, null, null,
                "Zone sensible"));
    }

    /* ---------------------------- droits ---------------------------- */

    @Test
    void sansJetonRenvoie401() throws Exception {
        mvc.perform(get(RULES)).andExpect(status().isUnauthorized());
    }

    @Test
    void lectureOuverteAuxTroisRolesEtRefuseeAuTechnicien() throws Exception {
        for (String r : List.of("operateur", "superviseur", "administrateur")) {
            mvc.perform(get(RULES).with(as(r, "u"))).andExpect(status().isOk());
        }
        mvc.perform(get(RULES).with(as("technicien", "t1"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/detection/zones/7001/rules/effective").with(as("technicien", "t1")))
            .andExpect(status().isForbidden());
    }

    @Test
    void operateurLitMaisNeModifiePas() throws Exception {
        DetectionRule t = template(RuleBootstrap.LOW_LEVEL);
        mvc.perform(put(RULES + "/" + t.id).with(as("operateur", "op1")).contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(t, 5, t.revision, "test"))).andExpect(status().isForbidden());
        mvc.perform(patch(RULES + "/" + t.id + "/enabled").with(as("operateur", "op1")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false,\"expectedVersion\":1,\"reason\":\"x\"}")).andExpect(status().isForbidden());
        mvc.perform(get(RULES + "/" + t.id + "/history").with(as("operateur", "op1"))).andExpect(status().isOk());
    }

    @Test
    void refusDAccesEstTraceDansLEvenementDAudit() throws Exception {
        mvc.perform(get(RULES).with(as("technicien", "tech-x"))).andExpect(status().isForbidden());
        assertTrue(events.stream(RuleAuditEvent.class).anyMatch(e ->
                e.eventType().equals("RULE_ACCESS_DENIED") && e.actor().equals("tech-x")));
    }

    @Test
    void superviseurNePeutPasModifierUnModeleParDefaut() throws Exception {
        DetectionRule t = template(RuleBootstrap.LOW_LEVEL);
        mvc.perform(put(RULES + "/" + t.id).with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(t, 5, t.revision, "test"))).andExpect(status().isForbidden());
        mvc.perform(put(RULES + "/" + t.id).with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(t, 5, t.revision, "ajustement"))).andExpect(status().isOk());
    }

    /* ---------------------------- lecture ---------------------------- */

    @Test
    void lesQuatreModelesParDefautExistentEtSontFiltrables() throws Exception {
        mvc.perform(get(RULES).param("scope", "DEFAULT").with(sup()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[?(@.code=='LEAK_PROBABLE')].type").value("MULTI_CRITERIA"))
            .andExpect(jsonPath("$.content[?(@.code=='PUMP_FAULT')].settings.assetState").value("FAULT"));
        mvc.perform(get(RULES).param("type", "SILENCE").param("scope", "DEFAULT").with(sup()))
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].code").value("SENSOR_SILENCE"));
        mvc.perform(get(RULES).param("q", "fuite").with(sup()))
            .andExpect(jsonPath("$.content[0].code").value("LEAK_PROBABLE"));
    }

    @Test
    void lesRegleEffectivesDUneZoneSontHeriteesPuisSurchargees() throws Exception {
        mvc.perform(get("/api/detection/zones/7001/rules/effective").with(sup()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(4))
            .andExpect(jsonPath("$[0].inherited").value(true));
        DetectionRule leak = template(RuleBootstrap.LEAK);
        mvc.perform(post(RULES).with(sup()).contentType(MediaType.APPLICATION_JSON).content(overrideBody(leak, 7001)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.scope").value("ZONE"))
            .andExpect(jsonPath("$.zoneId").value(7001))
            .andExpect(jsonPath("$.version").value(1));
        mvc.perform(get("/api/detection/zones/7001/rules/effective").with(sup()))
            .andExpect(jsonPath("$[?(@.rule.code=='LEAK_PROBABLE')].inherited").value(false))
            .andExpect(jsonPath("$[?(@.rule.code=='LOW_LEVEL')].inherited").value(true));
        // Une autre zone n'est pas affectee.
        mvc.perform(get("/api/detection/zones/7002/rules/effective").with(sup()))
            .andExpect(jsonPath("$[?(@.rule.code=='LEAK_PROBABLE')].inherited").value(true));
    }

    @Test
    void regleInconnue404() throws Exception {
        mvc.perform(get(RULES + "/999999").with(sup())).andExpect(status().isNotFound());
    }

    /* -------------------- surcharge de zone -------------------- */

    @Test
    void uneSecondeSurchargeDeLaMemeZoneEstRefusee409() throws Exception {
        DetectionRule leak = template(RuleBootstrap.LEAK);
        mvc.perform(post(RULES).with(sup()).contentType(MediaType.APPLICATION_JSON).content(overrideBody(leak, 7010)))
            .andExpect(status().isCreated());
        mvc.perform(post(RULES).with(sup()).contentType(MediaType.APPLICATION_JSON).content(overrideBody(leak, 7010)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ALREADY_EXISTS"));
    }

    @Test
    void surchargeSansMotifOuZoneInvalideRefusee400() throws Exception {
        DetectionRule leak = template(RuleBootstrap.LEAK);
        String noReason = json.writeValueAsString(new RuleDtos.CreateOverrideBody(leak.id, 7011, null, null, null, null, null, " "));
        mvc.perform(post(RULES).with(sup()).contentType(MediaType.APPLICATION_JSON).content(noReason))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("reason"));
        String badZone = json.writeValueAsString(new RuleDtos.CreateOverrideBody(leak.id, 0, null, null, null, null, null, "x"));
        mvc.perform(post(RULES).with(sup()).contentType(MediaType.APPLICATION_JSON).content(badZone))
            .andExpect(status().isBadRequest());
    }

    /* -------------------- modification, versions, audit -------------------- */

    @Test
    void uneModificationCreeExactementUneVersionAvecAuteurMotifEtDifferences() throws Exception {
        DetectionRule leak = template(RuleBootstrap.LEAK);
        JsonNode created = body(mvc.perform(post(RULES).with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content(overrideBody(leak, 7020))).andExpect(status().isCreated()));
        long id = created.path("id").asLong();
        DetectionRule rule = rules.findById(id).orElseThrow();
        long before = versions.findByRuleIdOrderByRevisionDesc(id).size();

        mvc.perform(put(RULES + "/" + id).with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(rule, lowerPersistence(rule), 1, "Reseau ancien, pics frequents")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(2))
            .andExpect(jsonPath("$.updatedBy").value("sup1"));

        List<DetectionRuleVersion> after = versions.findByRuleIdOrderByRevisionDesc(id);
        assertEquals(before + 1, after.size());
        DetectionRuleVersion v = after.get(0);
        assertEquals(2, v.revision);
        assertEquals("UPDATE", v.changeType);
        assertEquals("sup1", v.author);
        assertEquals("superviseur", v.authorRole);
        assertEquals("Reseau ancien, pics frequents", v.reason);
        assertTrue(v.diffJson.contains("settings.persistenceSeconds"));

        mvc.perform(get(RULES + "/" + id + "/history").with(sup()))
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].version").value(2))
            .andExpect(jsonPath("$[0].changes[0].field").value("settings.persistenceSeconds"))
            .andExpect(jsonPath("$[0].changes[0].after").value(String.valueOf(lowerPersistence(rule))))
            .andExpect(jsonPath("$[1].changeType").value("CREATE"));

        // Evenement d'audit : qui, quand, quoi, motif.
        assertTrue(events.stream(RuleAuditEvent.class).anyMatch(e -> e.eventType().equals("RULE_UPDATED")
                && e.ruleId().equals(id) && e.actor().equals("sup1") && e.version() == 2
                && e.reason().equals("Reseau ancien, pics frequents") && e.detail().contains("persistenceSeconds")));
    }

    @Test
    void conflitDeVersion409SansEcraser() throws Exception {
        DetectionRule leak = template(RuleBootstrap.LEAK);
        long id = body(mvc.perform(post(RULES).with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content(overrideBody(leak, 7030)))).path("id").asLong();
        DetectionRule rule = rules.findById(id).orElseThrow();
        mvc.perform(put(RULES + "/" + id).with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(rule, lowerPersistence(rule), 1, "premiere"))).andExpect(status().isOk());
        // Deuxieme client, encore sur la version 1.
        mvc.perform(put(RULES + "/" + id).with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(rule, 40, 1, "seconde")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"))
            .andExpect(jsonPath("$.currentVersion").value(2));
        assertEquals(lowerPersistence(rule),
                json.readValue(rules.findById(id).orElseThrow().settingsJson, RuleSettings.class).persistenceSeconds());
        assertEquals(2, versions.findByRuleIdOrderByRevisionDesc(id).size());
    }

    @Test
    void motifEtVersionObligatoires400() throws Exception {
        DetectionRule t = template(RuleBootstrap.SILENCE);
        mvc.perform(put(RULES + "/" + t.id).with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(t, 0, t.revision, "")))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[?(@.field=='reason')]").exists());
        String noVersion = "{\"name\":\"x\",\"severity\":\"LOW\",\"settings\":{},\"reason\":\"r\"}";
        mvc.perform(put(RULES + "/" + t.id).with(admin()).contentType(MediaType.APPLICATION_JSON).content(noVersion))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[?(@.field=='expectedVersion')]").exists());
    }

    @Test
    void valeurHorsBornes400AvecMessageExplicite() throws Exception {
        DetectionRule leak = template(RuleBootstrap.LEAK);
        long id = body(mvc.perform(post(RULES).with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content(overrideBody(leak, 7040)))).path("id").asLong();
        DetectionRule rule = rules.findById(id).orElseThrow();
        RuleSettings s = json.readValue(rule.settingsJson, RuleSettings.class);
        RuleSettings bad = new RuleSettings(s.operator(), List.of(
                new RuleSettings.Condition("PRESSURE", "LT", 500.0, "MAX", 10L), s.conditions().get(1)),
                s.windowSeconds(), s.persistenceSeconds(), null, null, null, null, null);
        String payload = json.writeValueAsString(new RuleDtos.UpdateBody(rule.name, rule.description, rule.severity, bad, 1, "test"));
        mvc.perform(put(RULES + "/" + id).with(sup()).contentType(MediaType.APPLICATION_JSON).content(payload))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("settings.conditions[0].value"))
            .andExpect(jsonPath("$.errors[0].message").value(org.hamcrest.Matchers.containsString("comprise entre")));
        assertEquals(1, rules.findById(id).orElseThrow().revision);
    }

    @Test
    void modificationSansChangementRefusee() throws Exception {
        DetectionRule t = template(RuleBootstrap.SILENCE);
        long id = body(mvc.perform(post(RULES).with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content(overrideBody(t, 7041)))).path("id").asLong();
        DetectionRule rule = rules.findById(id).orElseThrow();
        RuleSettings s = json.readValue(rule.settingsJson, RuleSettings.class);
        String same = json.writeValueAsString(new RuleDtos.UpdateBody(rule.name, rule.description, rule.severity, s, 1, "rien"));
        mvc.perform(put(RULES + "/" + id).with(sup()).contentType(MediaType.APPLICATION_JSON).content(same))
            .andExpect(status().isBadRequest());
    }

    /* -------------------- activation / desactivation -------------------- */

    @Test
    void desactiverPuisReactiverCreeDeuxVersionsEtDesEvenements() throws Exception {
        DetectionRule t = template(RuleBootstrap.LOW_LEVEL);
        long id = body(mvc.perform(post(RULES).with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content(overrideBody(t, 7050)))).path("id").asLong();
        mvc.perform(patch(RULES + "/" + id + "/enabled").with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false,\"expectedVersion\":1,\"reason\":\"Maintenance du reservoir\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.version").value(2));
        mvc.perform(patch(RULES + "/" + id + "/enabled").with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false,\"expectedVersion\":2,\"reason\":\"encore\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(patch(RULES + "/" + id + "/enabled").with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true,\"expectedVersion\":2,\"reason\":\"Fin de maintenance\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
        assertTrue(events.stream(RuleAuditEvent.class).anyMatch(e -> e.eventType().equals("RULE_DISABLED") && e.ruleId().equals(id)));
        assertTrue(events.stream(RuleAuditEvent.class).anyMatch(e -> e.eventType().equals("RULE_ENABLED") && e.ruleId().equals(id)));
    }

    /* -------------------- restauration -------------------- */

    @Test
    void restaurerUneVersionCreeUneNouvelleVersionSansReecrireLHistorique() throws Exception {
        DetectionRule leak = template(RuleBootstrap.LEAK);
        long id = body(mvc.perform(post(RULES).with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content(overrideBody(leak, 7060)))).path("id").asLong();
        DetectionRule rule = rules.findById(id).orElseThrow();
        long original = json.readValue(rule.settingsJson, RuleSettings.class).persistenceSeconds();
        mvc.perform(put(RULES + "/" + id).with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(rule, lowerPersistence(rule), 1, "test"))).andExpect(status().isOk());

        mvc.perform(post(RULES + "/" + id + "/restore/1").with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":2,\"reason\":\"Retour aux valeurs d'origine\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(3))
            .andExpect(jsonPath("$.settings.persistenceSeconds").value((int) original));
        mvc.perform(get(RULES + "/" + id + "/history").with(sup()))
            .andExpect(jsonPath("$.length()").value(3))
            .andExpect(jsonPath("$[0].changeType").value("RESTORE"))
            .andExpect(jsonPath("$[0].restoredFrom").value(1));
        mvc.perform(post(RULES + "/" + id + "/restore/99").with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":3,\"reason\":\"x\"}")).andExpect(status().isNotFound());
        mvc.perform(post(RULES + "/" + id + "/restore/1").with(sup()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":3,\"reason\":\"deja\"}")).andExpect(status().isBadRequest());
    }

    /* -------------------- validation sans enregistrement -------------------- */

    @Test
    void validerNEnregistreRien() throws Exception {
        long count = rules.count();
        String ok = json.writeValueAsString(new RuleDtos.ValidateBody(RuleType.SILENCE, "Silence", null, "MEDIUM",
                new RuleSettings(null, null, null, null, null, null, null, 30L, null)));
        mvc.perform(post(RULES + "/validate").with(sup()).contentType(MediaType.APPLICATION_JSON).content(ok))
            .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(true));
        String bad = json.writeValueAsString(new RuleDtos.ValidateBody(RuleType.SILENCE, "Silence", null, "MEDIUM",
                new RuleSettings(null, null, null, null, null, null, null, null, null)));
        mvc.perform(post(RULES + "/validate").with(sup()).contentType(MediaType.APPLICATION_JSON).content(bad))
            .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(false))
            .andExpect(jsonPath("$.errors[0].field").value("settings.silenceSeconds"));
        assertEquals(count, rules.count());
    }
}
