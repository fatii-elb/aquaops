package ma.aquaops.detection.ruleadmin;

import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import ma.aquaops.detection.ruleadmin.RuleDtos.*;
import ma.aquaops.detection.threshold.FieldError;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Gestion des regles de detection : lecture, surcharge par zone, modification avec verrou optimiste,
 * activation, restauration et historique.
 *
 * Chaque ecriture cree, dans la meme transaction, une version immuable (instantane, differences, auteur, motif, date)
 * et un evenement d'audit transmis a Kafka apres validation de la transaction. Le moteur de detection ne lit pas ces
 * tables mais detection_rule : EngineRuleSync y recopie la regle dans la meme transaction, et le moteur la prend en
 * compte au plus tard a son prochain rechargement (10 s), sans redeploiement.
 */
@Service
public class RuleAdminService {

    /** Utilisateur qui agit : nom (preferred_username), role le plus eleve, et droit sur les modeles par defaut. */
    public record Actor(String name, String role, boolean administrator) {
        public static Actor system() {
            return new Actor("system", null, true);
        }
    }

    private static final int MAX_PAGE_SIZE = 100;
    private static final int AUDIT_SUMMARY_LENGTH = 700;

    private final RuleAdminRuleRepository rules;
    private final RuleAdminVersionRepository versions;
    private final RuleValidator validator;
    private final JsonMapper json;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public RuleAdminService(RuleAdminRuleRepository rules, RuleAdminVersionRepository versions,
                            RuleValidator validator, JsonMapper json, Clock clock, ApplicationEventPublisher events) {
        this.rules = rules;
        this.versions = versions;
        this.validator = validator;
        this.json = json;
        this.clock = clock;
        this.events = events;
    }

    /* ------------------------------ lecture ------------------------------ */

    @Transactional(readOnly = true)
    public RulePage search(Integer zoneId, String scope, RuleType type, String severity, Boolean enabled,
                           String text, int page, int size) {
        String like = text == null || text.isBlank() ? null : "%" + text.trim().toLowerCase() + "%";
        Specification<DetectionRule> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (zoneId != null) {
                p.add(cb.equal(root.get("zoneId"), zoneId));
            } else if ("DEFAULT".equalsIgnoreCase(scope)) {
                p.add(cb.isNull(root.get("zoneId")));
            } else if ("ZONE".equalsIgnoreCase(scope)) {
                p.add(cb.isNotNull(root.get("zoneId")));
            }
            if (type != null) {
                p.add(cb.equal(root.get("type"), type));
            }
            if (severity != null && !severity.isBlank()) {
                p.add(cb.equal(root.get("severity"), severity));
            }
            if (enabled != null) {
                p.add(cb.equal(root.get("enabled"), enabled));
            }
            if (like != null) {
                p.add(cb.or(cb.like(cb.lower(root.get("name")), like), cb.like(cb.lower(root.get("code")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));
        var result = rules.findAll(spec, PageRequest.of(Math.max(0, page), safeSize, Sort.by("code", "zoneId", "id")));
        return new RulePage(result.getContent().stream().map(this::view).toList(), result.getNumber(),
                result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public RuleView get(long id) {
        return view(load(id));
    }

    /** Regles effectives d'une zone : la surcharge de la zone quand elle existe, sinon le modele par defaut. */
    @Transactional(readOnly = true)
    public List<EffectiveRuleView> effective(int zoneId) {
        Map<String, DetectionRule> overrides = rules.findByZoneId(zoneId).stream()
                .collect(Collectors.toMap(r -> r.code, Function.identity()));
        List<EffectiveRuleView> result = new ArrayList<>();
        for (DetectionRule template : rules.findByZoneIdIsNullOrderByCodeAsc()) {
            DetectionRule override = overrides.get(template.code);
            result.add(override != null
                    ? new EffectiveRuleView(false, view(override))
                    : new EffectiveRuleView(true, view(template)));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<VersionView> history(long id) {
        load(id);
        return versions.findByRuleIdOrderByRevisionDesc(id).stream().map(this::versionView).toList();
    }

    @Transactional(readOnly = true)
    public ValidationResult validate(ValidateBody body) {
        List<FieldError> errors = validator.validate(body.type(), body.name(), body.description(), body.severity(),
                body.settings());
        return new ValidationResult(errors.isEmpty(), errors);
    }

    /* ----------------------------- ecriture ----------------------------- */

    /** Cree la surcharge d'une zone a partir d'un modele par defaut. */
    @Transactional
    public RuleView createOverride(CreateOverrideBody body, Actor actor) {
        List<FieldError> errors = new ArrayList<>();
        if (body == null || body.sourceRuleId() == null) {
            throw new RuleExceptions.Invalid(List.of(new FieldError("sourceRuleId", "Le modele par defaut est obligatoire.")));
        }
        if (body.zoneId() == null || body.zoneId() < 1) {
            errors.add(new FieldError("zoneId", "L'identifiant de zone doit etre positif."));
        }
        requireReason(errors, body.reason());
        if (!errors.isEmpty()) {
            throw new RuleExceptions.Invalid(errors);
        }
        DetectionRule source = load(body.sourceRuleId());
        if (!source.isDefault()) {
            throw new RuleExceptions.Invalid(List.of(new FieldError("sourceRuleId", "La source doit etre un modele par defaut.")));
        }
        RuleSnapshot template = snapshot(source);
        RuleSnapshot wanted = new RuleSnapshot(template.code(),
                body.name() != null ? body.name().trim() : template.name(),
                body.description() != null ? body.description() : template.description(),
                template.type(), body.zoneId(),
                body.severity() != null ? body.severity() : template.severity(),
                body.enabled() != null ? body.enabled() : template.enabled(),
                body.settings() != null ? body.settings() : template.settings());
        DetectionRule created = insert(wanted, template, body.reason().trim(), actor);
        return view(created);
    }

    @Transactional
    public RuleView update(long id, UpdateBody body, Actor actor) {
        DetectionRule rule = load(id);
        checkRights(rule, actor);
        List<FieldError> errors = new ArrayList<>();
        requireReason(errors, body.reason());
        requireVersion(errors, body.expectedVersion());
        if (!errors.isEmpty()) {
            throw new RuleExceptions.Invalid(errors);
        }
        checkVersion(rule, body.expectedVersion());
        RuleSnapshot before = snapshot(rule);
        RuleSnapshot after = new RuleSnapshot(before.code(), body.name() == null ? null : body.name().trim(),
                body.description(), before.type(), before.zoneId(), body.severity(), before.enabled(), body.settings());
        failIfInvalid(after);
        failIfUnchanged(before, after);
        return view(apply(rule, before, after, "UPDATE", null, body.reason().trim(), actor, "RULE_UPDATED"));
    }

    @Transactional
    public RuleView setEnabled(long id, EnabledBody body, Actor actor) {
        DetectionRule rule = load(id);
        checkRights(rule, actor);
        List<FieldError> errors = new ArrayList<>();
        if (body.enabled() == null) {
            errors.add(new FieldError("enabled", "L'etat souhaite (true ou false) est obligatoire."));
        }
        requireReason(errors, body.reason());
        requireVersion(errors, body.expectedVersion());
        if (!errors.isEmpty()) {
            throw new RuleExceptions.Invalid(errors);
        }
        checkVersion(rule, body.expectedVersion());
        if (rule.enabled == body.enabled()) {
            throw new RuleExceptions.Invalid(List.of(new FieldError("enabled",
                    body.enabled() ? "La regle est deja activee." : "La regle est deja desactivee.")));
        }
        RuleSnapshot before = snapshot(rule);
        RuleSnapshot after = new RuleSnapshot(before.code(), before.name(), before.description(), before.type(),
                before.zoneId(), before.severity(), body.enabled(), before.settings());
        return view(apply(rule, before, after, body.enabled() ? "ENABLE" : "DISABLE", null, body.reason().trim(), actor,
                body.enabled() ? "RULE_ENABLED" : "RULE_DISABLED"));
    }

    /** Restaure les valeurs d'une version passee : cree une NOUVELLE version, l'historique n'est jamais reecrit. */
    @Transactional
    public RuleView restore(long id, int targetVersion, RestoreBody body, Actor actor) {
        DetectionRule rule = load(id);
        checkRights(rule, actor);
        List<FieldError> errors = new ArrayList<>();
        requireReason(errors, body.reason());
        requireVersion(errors, body.expectedVersion());
        if (!errors.isEmpty()) {
            throw new RuleExceptions.Invalid(errors);
        }
        checkVersion(rule, body.expectedVersion());
        DetectionRuleVersion target = versions.findByRuleIdAndRevision(id, targetVersion)
                .orElseThrow(() -> new RuleExceptions.NotFound("Version " + targetVersion + " introuvable pour cette regle."));
        RuleSnapshot before = snapshot(rule);
        RuleSnapshot old = read(target.snapshotJson, RuleSnapshot.class);
        RuleSnapshot after = new RuleSnapshot(before.code(), old.name(), old.description(), before.type(),
                before.zoneId(), old.severity(), old.enabled(), old.settings());
        failIfInvalid(after);
        failIfUnchanged(before, after);
        return view(apply(rule, before, after, "RESTORE", targetVersion, body.reason().trim(), actor, "RULE_RESTORED"));
    }

    /* -------------------- amorcage (modeles par defaut) -------------------- */

    /** Cree un modele par defaut ou une surcharge au demarrage, sans passer par une requete HTTP. Sans effet si elle existe. */
    @Transactional
    public boolean seed(RuleSnapshot wanted, String reason) {
        if (rules.findByCodeAndScopeKey(wanted.code(), DetectionRule.scopeKeyOf(wanted.zoneId())).isPresent()) {
            return false;
        }
        insert(wanted, null, reason, Actor.system());
        return true;
    }

    /**
     * Realigne sur {@code wanted} une regle creee a l'amorcage que personne n'a modifiee depuis (version 1, auteur
     * « system »). Une regle deja modifiee par une personne, ou deja identique, n'est jamais touchee. Cree une
     * nouvelle version (l'historique n'est pas reecrit) ; la regle reste « system » : elle n'est donc pas recopiee
     * vers le moteur, qui garde la sienne.
     *
     * @return vrai si la regle a ete realignee
     */
    @Transactional
    public boolean alignUntouchedTemplate(RuleSnapshot wanted, String reason) {
        DetectionRule rule = rules.findByCodeAndScopeKey(wanted.code(), DetectionRule.scopeKeyOf(wanted.zoneId()))
                .orElse(null);
        if (rule == null || rule.revision != 1 || !"system".equals(rule.updatedBy)) {
            return false;
        }
        RuleSnapshot before = snapshot(rule);
        if (RuleDiff.diff(before, wanted).isEmpty()) {
            return false;
        }
        failIfInvalid(wanted);
        apply(rule, before, wanted, "UPDATE", null, reason, Actor.system(), "RULE_UPDATED");
        return true;
    }

    @Transactional(readOnly = true)
    public DetectionRule findTemplate(String code) {
        return rules.findByCodeAndScopeKey(code, DetectionRule.DEFAULT_SCOPE).orElse(null);
    }

    /* ------------------------------- interne ------------------------------- */

    private DetectionRule insert(RuleSnapshot wanted, RuleSnapshot baseline, String reason, Actor actor) {
        failIfInvalid(wanted);
        String scopeKey = DetectionRule.scopeKeyOf(wanted.zoneId());
        if (rules.findByCodeAndScopeKey(wanted.code(), scopeKey).isPresent()) {
            throw new RuleExceptions.Conflict("ALREADY_EXISTS",
                    "Une regle " + wanted.code() + " existe deja pour cette zone.", null);
        }
        Instant now = clock.instant();
        DetectionRule rule = new DetectionRule();
        rule.code = wanted.code();
        rule.scopeKey = scopeKey;
        rule.zoneId = wanted.zoneId();
        rule.type = wanted.type();
        rule.revision = 1;
        rule.createdAt = now;
        copy(wanted, rule);
        rule.updatedAt = now;
        rule.updatedBy = actor.name();
        DetectionRule saved = rules.saveAndFlush(rule);
        List<FieldChange> changes = RuleDiff.diff(baseline, wanted);
        recordVersion(saved, wanted, changes, "CREATE", null, reason, actor, now);
        publish("RULE_CREATED", saved, changes, reason, actor, now);
        return saved;
    }

    private DetectionRule apply(DetectionRule rule, RuleSnapshot before, RuleSnapshot after, String changeType,
                                Integer restoredFrom, String reason, Actor actor, String eventType) {
        Instant now = clock.instant();
        copy(after, rule);
        rule.revision = rule.revision + 1;
        rule.updatedAt = now;
        rule.updatedBy = actor.name();
        DetectionRule saved = rules.saveAndFlush(rule);
        List<FieldChange> changes = RuleDiff.diff(before, after);
        recordVersion(saved, after, changes, changeType, restoredFrom, reason, actor, now);
        publish(eventType, saved, changes, reason, actor, now);
        return saved;
    }

    private void copy(RuleSnapshot from, DetectionRule to) {
        to.name = from.name();
        to.description = from.description();
        to.severity = from.severity();
        to.enabled = from.enabled();
        to.settingsJson = write(from.settings());
    }

    private void recordVersion(DetectionRule rule, RuleSnapshot snapshot, List<FieldChange> changes, String changeType,
                               Integer restoredFrom, String reason, Actor actor, Instant now) {
        DetectionRuleVersion v = new DetectionRuleVersion();
        v.ruleId = rule.id;
        v.revision = rule.revision;
        v.changeType = changeType;
        v.snapshotJson = write(snapshot);
        v.diffJson = write(changes);
        v.author = actor.name();
        v.authorRole = actor.role();
        v.reason = reason;
        v.restoredFrom = restoredFrom;
        v.createdAt = now;
        versions.saveAndFlush(v);
    }

    private void publish(String eventType, DetectionRule rule, List<FieldChange> changes, String reason, Actor actor,
                         Instant now) {
        String detail = "version " + rule.revision + (rule.zoneId == null ? ", modele par defaut" : ", zone " + rule.zoneId)
                + " : " + RuleDiff.summarize(changes, AUDIT_SUMMARY_LENGTH) + " (motif : " + reason + ")";
        events.publishEvent(new RuleAuditEvent(RuleAuditEvent.VERSION, eventType, rule.id, rule.code, rule.zoneId,
                rule.revision, actor.name(), actor.role(), reason, changes, detail, now));
    }

    private void failIfInvalid(RuleSnapshot s) {
        List<FieldError> errors = validator.validate(s.type(), s.name(), s.description(), s.severity(), s.settings());
        if (!errors.isEmpty()) {
            throw new RuleExceptions.Invalid(errors);
        }
    }

    private static void failIfUnchanged(RuleSnapshot before, RuleSnapshot after) {
        if (RuleDiff.diff(before, after).isEmpty()) {
            throw new RuleExceptions.Invalid(List.of(new FieldError("settings", "Aucune modification a enregistrer.")));
        }
    }

    private static void requireReason(List<FieldError> errors, String reason) {
        if (reason == null || reason.isBlank()) {
            errors.add(new FieldError("reason", "Le motif de la modification est obligatoire."));
        } else if (reason.trim().length() > 500) {
            errors.add(new FieldError("reason", "Le motif ne doit pas depasser 500 caracteres."));
        }
    }

    private static void requireVersion(List<FieldError> errors, Integer expectedVersion) {
        if (expectedVersion == null) {
            errors.add(new FieldError("expectedVersion", "La version lue par le client est obligatoire (verrou optimiste)."));
        }
    }

    private static void checkVersion(DetectionRule rule, Integer expectedVersion) {
        if (expectedVersion != rule.revision) {
            throw new RuleExceptions.Conflict("VERSION_CONFLICT",
                    "La regle a ete modifiee entre-temps (version " + rule.revision + "). Rechargez-la avant de reessayer.",
                    rule.revision);
        }
    }

    /** Un modele par defaut s'applique a toutes les zones : seul l'administrateur peut le modifier. */
    private static void checkRights(DetectionRule rule, Actor actor) {
        if (rule.isDefault() && !actor.administrator()) {
            throw new RuleExceptions.Forbidden("Seul un administrateur peut modifier un modele par defaut.");
        }
    }

    private DetectionRule load(long id) {
        return rules.findById(id).orElseThrow(() -> new RuleExceptions.NotFound("Regle introuvable."));
    }

    private RuleSnapshot snapshot(DetectionRule r) {
        return new RuleSnapshot(r.code, r.name, r.description, r.type, r.zoneId, r.severity, r.enabled,
                read(r.settingsJson, RuleSettings.class));
    }

    private RuleView view(DetectionRule r) {
        return new RuleView(r.id, r.code, r.name, r.description, r.type, r.isDefault() ? "DEFAULT" : "ZONE", r.zoneId,
                r.severity, r.enabled, r.revision, read(r.settingsJson, RuleSettings.class), r.createdAt, r.updatedAt,
                r.updatedBy);
    }

    private VersionView versionView(DetectionRuleVersion v) {
        FieldChange[] changes = read(v.diffJson, FieldChange[].class);
        return new VersionView(v.revision, v.changeType, v.author, v.authorRole, v.reason, v.restoredFrom, v.createdAt,
                List.of(changes), read(v.snapshotJson, RuleSnapshot.class));
    }

    private String write(Object value) {
        return json.writeValueAsString(value);
    }

    private <T> T read(String text, Class<T> type) {
        return json.readValue(text, type);
    }
}
