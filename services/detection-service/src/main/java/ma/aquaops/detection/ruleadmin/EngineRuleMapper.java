package ma.aquaops.detection.ruleadmin;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import ma.aquaops.detection.rules.dynamic.DetectionRuleCondition;

/**
 * Traduit une regle de l'API de gestion (T-05) en regle du moteur de detection (table detection_rule).
 * Classe pure, sans acces aux donnees : toute la logique de correspondance est ici et se teste seule.
 *
 * <p>Seules les regles que le moteur sait evaluer sont traduites : seuil, multicritere et etat d'actif, pour les
 * codes LEAK_PROBABLE, LOW_LEVEL et PUMP_FAULT. Le silence capteur, la variation et l'ecart a la ligne de base n'ont
 * pas d'evaluation dans le moteur (le silence est traite par SilenceDetector) : ils ne sont pas traduits.
 *
 * <p>Le resultat est refuse (vide) quand le moteur le rejetterait au chargement : DetectionRuleCache lance une
 * exception pour toute regle hors bornes et garderait alors les anciennes regles pour tout le monde.
 */
final class EngineRuleMapper {

    /** Ecart maximal entre les mesures de deux conditions d'une meme regle (meme valeur que l'amorcage du moteur). */
    static final int MAX_CONDITION_SKEW_SECONDS = 30;

    /** Code de regle d'administration -> type d'anomalie emis par le moteur. */
    private static final Map<String, String> ANOMALY_TYPE_BY_CODE = Map.of(
            "LEAK_PROBABLE", "LEAK_SUSPECTED",
            "LOW_LEVEL", "LOW_LEVEL",
            "PUMP_FAULT", "PUMP_FAULT");

    /**
     * Identifiants des regles par defaut du moteur (DetectionRuleBootstrap). Les reprendre fait mettre a jour la regle
     * existante au lieu d'en creer une seconde pour le meme type d'anomalie.
     */
    private static final Map<String, String> DEFAULT_RULE_ID_BY_CODE = Map.of(
            "LEAK_PROBABLE", "c0a80123-4567-489a-8abc-1234567890ab",
            "LOW_LEVEL", "c0a80123-4567-489a-8abc-1234567890ac",
            "PUMP_FAULT", "c0a80123-4567-489a-8abc-1234567890ad");

    private static final Map<String, String> UNIT_BY_QUANTITY = Map.of(
            "PRESSURE", "bar",
            "FLOW", "m3/h",
            "LEVEL", "m");

    private static final Set<String> METRICS = Set.of("PRESSURE", "FLOW", "LEVEL", "PUMP_STATE");
    private static final Set<String> AGGREGATIONS = Set.of("LAST", "AVG", "MIN", "MAX");
    private static final Set<String> COMPARATORS = Set.of("LT", "LTE", "GT", "GTE", "EQ");
    private static final Set<String> SEVERITIES = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    private EngineRuleMapper() {
    }

    /** Regle du moteur, avec les memes champs que DetectionRuleEntity (hors version, geree par la synchronisation). */
    record Projection(
            String ruleId,
            String name,
            String anomalyType,
            Integer scopeZoneId,
            String conditionOperator,
            List<DetectionRuleCondition> conditions,
            int persistenceSeconds,
            int cooldownSeconds,
            double hysteresisPercent,
            int minSensors,
            int maxConditionSkewSeconds,
            String severity,
            boolean enabled) {
    }

    /** Identifiant stable de la regle moteur d'une surcharge de zone : le meme a chaque synchronisation. */
    static String zoneRuleId(String code, int zoneId) {
        String key = "aquaops-admin-rule:" + code + ":zone:" + zoneId;
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }

    static Optional<Projection> project(RuleSnapshot snapshot) {
        if (snapshot == null || snapshot.code() == null || snapshot.type() == null || snapshot.settings() == null) {
            return Optional.empty();
        }
        String anomalyType = ANOMALY_TYPE_BY_CODE.get(snapshot.code());
        if (anomalyType == null) {
            return Optional.empty();
        }
        List<DetectionRuleCondition> conditions = conditionsOf(snapshot);
        if (conditions == null || conditions.isEmpty()) {
            return Optional.empty();
        }
        RuleSettings settings = snapshot.settings();
        String ruleId = snapshot.zoneId() == null
                ? DEFAULT_RULE_ID_BY_CODE.get(snapshot.code())
                : zoneRuleId(snapshot.code(), snapshot.zoneId());
        Projection projection = new Projection(
                ruleId,
                snapshot.name(),
                anomalyType,
                snapshot.zoneId(),
                settings.operator() == null ? "AND" : settings.operator().toUpperCase(Locale.ROOT),
                conditions,
                clampToInt(settings.persistenceSeconds(), 0),
                clampToInt(settings.cooldownSeconds(), 0),
                settings.hysteresisPercent() == null ? 0 : settings.hysteresisPercent(),
                settings.minSensors() == null ? 1 : settings.minSensors(),
                MAX_CONDITION_SKEW_SECONDS,
                snapshot.severity(),
                snapshot.enabled());
        return acceptedByEngine(projection) ? Optional.of(projection) : Optional.empty();
    }

    private static List<DetectionRuleCondition> conditionsOf(RuleSnapshot snapshot) {
        RuleSettings settings = snapshot.settings();
        switch (snapshot.type()) {
            case THRESHOLD, MULTI_CRITERIA:
                return numericConditions(settings);
            case ASSET_STATE:
                String state = settings.assetState() == null ? "FAULT" : settings.assetState().toUpperCase(Locale.ROOT);
                return List.of(new DetectionRuleCondition(
                        "PUMP_STATE", "EQ", null, state, "LAST", MAX_CONDITION_SKEW_SECONDS, 1, null));
            default:
                return null;
        }
    }

    private static List<DetectionRuleCondition> numericConditions(RuleSettings settings) {
        List<DetectionRuleCondition> result = new ArrayList<>();
        for (RuleSettings.Condition c : settings.conditionsOrEmpty()) {
            if (c == null || c.quantity() == null || c.comparator() == null || c.value() == null) {
                return null;
            }
            String quantity = c.quantity().toUpperCase(Locale.ROOT);
            Long window = c.windowSeconds() != null ? c.windowSeconds() : settings.windowSeconds();
            result.add(new DetectionRuleCondition(
                    quantity,
                    c.comparator().toUpperCase(Locale.ROOT),
                    c.value(),
                    null,
                    c.aggregate() == null ? "AVG" : c.aggregate().toUpperCase(Locale.ROOT),
                    clampToInt(window, 1),
                    c.minimumSamples() == null ? 1 : c.minimumSamples(),
                    UNIT_BY_QUANTITY.get(quantity),
                    c.persistenceSeconds() == null ? null : clampToInt(c.persistenceSeconds(), 0)));
        }
        return result;
    }

    /** Memes controles que DetectionRuleCache.validate : ce qu'il refuserait ne doit jamais arriver dans la table. */
    private static boolean acceptedByEngine(Projection p) {
        if (p.ruleId() == null || p.name() == null || p.name().isBlank() || p.name().length() > 120
                || p.severity() == null || !SEVERITIES.contains(p.severity())
                || !("AND".equals(p.conditionOperator()) || "OR".equals(p.conditionOperator()))
                || p.persistenceSeconds() < 0 || p.cooldownSeconds() < 0
                || !Double.isFinite(p.hysteresisPercent()) || p.hysteresisPercent() < 0 || p.hysteresisPercent() > 50
                || p.minSensors() < 1 || p.minSensors() > 100
                || p.maxConditionSkewSeconds() < 0
                || p.conditions() == null || p.conditions().isEmpty()) {
            return false;
        }
        for (DetectionRuleCondition c : p.conditions()) {
            if (c.metric() == null || !METRICS.contains(c.metric())
                    || c.effectiveWindowSeconds() < 1 || c.effectiveMinimumSamples() < 1
                    || c.effectivePersistenceSeconds() < 0
                    || !AGGREGATIONS.contains(c.effectiveAggregation())) {
                return false;
            }
            if ("PUMP_STATE".equals(c.metric())) {
                if (c.state() == null || !"EQ".equals(c.operator())) {
                    return false;
                }
            } else if (c.value() == null || !Double.isFinite(c.value()) || !COMPARATORS.contains(c.operator())) {
                return false;
            }
        }
        return true;
    }

    private static int clampToInt(Long value, int fallback) {
        if (value == null) {
            return fallback;
        }
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
    }
}
