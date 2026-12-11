package ma.aquaops.detection.ruleadmin;

import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import ma.aquaops.detection.rules.dynamic.DetectionRuleEntity;
import ma.aquaops.detection.rules.dynamic.DetectionRuleRepository;
import ma.aquaops.detection.rules.dynamic.DetectionRuleVersionEntity;
import ma.aquaops.detection.rules.dynamic.DetectionRuleVersionId;
import ma.aquaops.detection.rules.dynamic.DetectionRuleVersionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * Relie l'API de gestion des regles (T-05, table rule_admin_rule) au moteur de detection (table detection_rule).
 *
 * <p>Le moteur ne lit que detection_rule (DetectionRuleCache, rechargee toutes les 10 s). Une modification faite par
 * l'API est donc recopiee ici, dans la meme transaction que l'ecriture (evenement BEFORE_COMMIT) : si l'une echoue,
 * l'autre est annulee. Un balayage periodique rejoue la meme recopie et corrige tout ecart (demarrage, ancienne
 * donnee, regle modifiee a la main en base).
 *
 * <p>Seules les regles modifiees par une personne sont recopiees (updated_by different de « system »). Les regles
 * creees a l'amorcage restent celles du moteur : leur formulation differe legerement et les recopier changerait le
 * comportement de detection sans que personne l'ait demande.
 *
 * <p>Desactivation : detection.rules.sync.enabled=false (l'API redevient purement documentaire).
 */
@Component
@ConditionalOnProperty(name = "detection.rules.sync.enabled", havingValue = "true", matchIfMissing = true)
public class EngineRuleSync {

    private static final Logger log = LoggerFactory.getLogger(EngineRuleSync.class);
    private static final String SEED_AUTHOR = "system";

    private final RuleAdminRuleRepository adminRules;
    private final DetectionRuleRepository engineRules;
    private final DetectionRuleVersionRepository engineVersions;
    private final JsonMapper json;
    private final Clock clock;

    public EngineRuleSync(RuleAdminRuleRepository adminRules, DetectionRuleRepository engineRules,
                          DetectionRuleVersionRepository engineVersions, JsonMapper json, Clock clock) {
        this.adminRules = adminRules;
        this.engineRules = engineRules;
        this.engineVersions = engineVersions;
        this.json = json;
        this.clock = clock;
    }

    /** Apres chaque ecriture de l'API : recopie la regle concernee, dans la transaction de l'ecriture. */
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onRuleEvent(RuleAuditEvent event) {
        if (event == null || event.ruleId() == null) {
            return;
        }
        adminRules.findById(event.ruleId()).ifPresent(this::project);
    }

    /** Balayage de toutes les regles : idempotent, ne touche pas ce qui est deja identique. */
    @Scheduled(fixedDelayString = "${detection.rules.sync-ms:30000}",
            initialDelayString = "${detection.rules.sync-initial-ms:5000}")
    @Transactional
    public void syncAll() {
        for (DetectionRule rule : adminRules.findAll()) {
            project(rule);
        }
    }

    private void project(DetectionRule rule) {
        if (rule.updatedBy == null || (SEED_AUTHOR.equals(rule.updatedBy) && rule.zoneId == null)) {
            return;
        }
        Optional<EngineRuleMapper.Projection> projection = translate(rule);
        if (projection.isEmpty()) {
            log.debug("Regle {} (zone {}) non recopiee vers le moteur : type ou valeurs non pris en charge",
                    rule.code, rule.zoneId);
            return;
        }
        upsert(projection.get(), rule);
    }

    private Optional<EngineRuleMapper.Projection> translate(DetectionRule rule) {
        try {
            RuleSettings settings = json.readValue(rule.settingsJson, RuleSettings.class);
            return EngineRuleMapper.project(new RuleSnapshot(rule.code, rule.name, rule.description, rule.type,
                    rule.zoneId, rule.severity, rule.enabled, settings));
        } catch (RuntimeException e) {
            log.warn("Regle {} (zone {}) illisible, non recopiee vers le moteur : {}", rule.code, rule.zoneId, e.toString());
            return Optional.empty();
        }
    }

    private void upsert(EngineRuleMapper.Projection p, DetectionRule source) {
        String conditionsJson = json.writeValueAsString(p.conditions());
        DetectionRuleEntity existing = engineRules.findById(p.ruleId()).orElse(null);
        if (existing != null && sameAs(existing, p, conditionsJson)) {
            return;
        }
        DetectionRuleEntity entity = existing != null ? existing : new DetectionRuleEntity();
        entity.ruleId = p.ruleId();
        entity.name = p.name();
        entity.anomalyType = p.anomalyType();
        entity.scopeZoneId = p.scopeZoneId();
        entity.conditionOperator = p.conditionOperator();
        entity.conditionsJson = conditionsJson;
        entity.persistenceSeconds = p.persistenceSeconds();
        entity.cooldownSeconds = p.cooldownSeconds();
        entity.hysteresisPercent = p.hysteresisPercent();
        entity.minSensors = p.minSensors();
        entity.maxConditionSkewSeconds = p.maxConditionSkewSeconds();
        entity.severity = p.severity();
        entity.enabled = p.enabled();
        // Nouvelle version : le moteur remet a zero l'etat de la regle (attente, cooldown) quand elle change.
        int version = existing == null ? 1 : existing.version + 1;
        while (engineVersions.existsById(new DetectionRuleVersionId(entity.ruleId, version))) {
            version++;
        }
        entity.version = version;
        engineRules.save(entity);
        recordVersion(entity, source);
        log.info("Regle {} (zone {}) recopiee vers le moteur : {} version {}",
                source.code, source.zoneId, entity.ruleId, entity.version);
    }

    private void recordVersion(DetectionRuleEntity entity, DetectionRule source) {
        DetectionRuleVersionEntity version = new DetectionRuleVersionEntity();
        version.ruleId = entity.ruleId;
        version.version = entity.version;
        version.snapshotJson = json.writeValueAsString(entity);
        version.differenceJson = "{}";
        version.authoredBy = truncate(source.updatedBy, 120);
        version.changeReason = truncate("Recopie de la regle d'administration " + source.id
                + " (version " + source.revision + ")", 500);
        version.createdAt = clock.instant();
        engineVersions.save(version);
    }

    private static boolean sameAs(DetectionRuleEntity e, EngineRuleMapper.Projection p, String conditionsJson) {
        return Objects.equals(e.name, p.name())
                && Objects.equals(e.anomalyType, p.anomalyType())
                && Objects.equals(e.scopeZoneId, p.scopeZoneId())
                && Objects.equals(e.conditionOperator, p.conditionOperator())
                && Objects.equals(e.conditionsJson, conditionsJson)
                && e.persistenceSeconds == p.persistenceSeconds()
                && e.cooldownSeconds == p.cooldownSeconds()
                && Double.compare(e.hysteresisPercent, p.hysteresisPercent()) == 0
                && e.minSensors == p.minSensors()
                && e.maxConditionSkewSeconds == p.maxConditionSkewSeconds()
                && Objects.equals(e.severity, p.severity())
                && e.enabled == p.enabled();
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
