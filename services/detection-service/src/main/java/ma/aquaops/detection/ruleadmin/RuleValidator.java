package ma.aquaops.detection.ruleadmin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import ma.aquaops.detection.anomaly.Severity;
import ma.aquaops.detection.threshold.FieldError;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Validation d'une regle avant enregistrement : schema, bornes de surete (table rule_bounds) et coherence.
 * Renvoie une liste d'erreurs par champ (vide si tout est valide) ; ne modifie rien.
 */
@Component
public class RuleValidator {

    static final Set<String> QUANTITIES = Set.of("PRESSURE", "FLOW", "LEVEL");
    static final Set<String> COMPARATORS = Set.of("LT", "LTE", "GT", "GTE");
    static final Set<String> AGGREGATES = Set.of("AVG", "MIN", "MAX", "LAST");
    static final Set<String> OPERATORS = Set.of("AND", "OR");
    static final Set<String> ASSET_STATES = Set.of("FAULT", "NORMAL");
    static final int MAX_CONDITIONS = 6;
    /** Plafond du nombre minimal de mesures exige dans la fenetre d'une condition. */
    static final int MAX_MINIMUM_SAMPLES = 1000;
    /** Plafond de l'ecart a la ligne de base, en ecarts-types. */
    static final double MAX_DEVIATIONS = 20.0;

    private final RuleBoundsRepository boundsRepository;
    private final long maxDurationSeconds;

    public RuleValidator(RuleBoundsRepository boundsRepository,
                         @Value("${detection.rules.max-duration-seconds:86400}") long maxDurationSeconds) {
        this.boundsRepository = boundsRepository;
        this.maxDurationSeconds = maxDurationSeconds;
    }

    public long maxDurationSeconds() {
        return maxDurationSeconds;
    }

    public List<FieldError> validate(RuleType type, String name, String description, String severity, RuleSettings s) {
        List<FieldError> errors = new ArrayList<>();
        validateIdentity(errors, name, description, severity);
        if (type == null) {
            errors.add(new FieldError("type", "Le type de regle est obligatoire."));
            return errors;
        }
        if (s == null) {
            errors.add(new FieldError("settings", "Les parametres de la regle sont obligatoires."));
            return errors;
        }
        Map<String, RuleBounds> bounds = boundsRepository.findAll().stream()
                .collect(Collectors.toMap(b -> b.quantity, Function.identity()));

        duration(errors, "settings.windowSeconds", s.windowSeconds(), 1);
        duration(errors, "settings.persistenceSeconds", s.persistenceSeconds(), 0);
        duration(errors, "settings.cooldownSeconds", s.cooldownSeconds(), 0);
        if (s.hysteresisPercent() != null
                && (!Double.isFinite(s.hysteresisPercent()) || s.hysteresisPercent() < 0 || s.hysteresisPercent() > 50)) {
            errors.add(new FieldError("settings.hysteresisPercent", "L'hysteresis doit etre comprise entre 0 et 50 %."));
        }
        if (s.minSensors() != null && (s.minSensors() < 1 || s.minSensors() > 100)) {
            errors.add(new FieldError("settings.minSensors", "Le quorum de capteurs doit etre compris entre 1 et 100."));
        }
        if (s.operator() != null && !OPERATORS.contains(s.operator())) {
            errors.add(new FieldError("settings.operator", "L'operateur doit etre AND ou OR."));
        }
        if (s.windowSeconds() != null && s.persistenceSeconds() != null && s.persistenceSeconds() > s.windowSeconds()) {
            errors.add(new FieldError("settings.persistenceSeconds", "La persistance ne peut pas depasser la fenetre d'evaluation."));
        }

        switch (type) {
            case THRESHOLD -> validateThreshold(errors, s, bounds);
            case MULTI_CRITERIA -> validateMulti(errors, s, bounds);
            case SILENCE -> validateSilence(errors, s);
            case ASSET_STATE -> validateAssetState(errors, s);
            case VARIATION -> validateVariation(errors, s, bounds);
            case BASELINE_DEVIATION -> validateBaseline(errors, s, bounds);
        }
        return errors;
    }

    private void validateIdentity(List<FieldError> errors, String name, String description, String severity) {
        if (name == null || name.isBlank()) {
            errors.add(new FieldError("name", "Le nom est obligatoire."));
        } else if (name.trim().length() > 120) {
            errors.add(new FieldError("name", "Le nom ne doit pas depasser 120 caracteres."));
        }
        if (description != null && description.length() > 1000) {
            errors.add(new FieldError("description", "La description ne doit pas depasser 1000 caracteres."));
        }
        if (severity == null || severity.isBlank()) {
            errors.add(new FieldError("severity", "La criticite est obligatoire."));
        } else {
            try {
                Severity.valueOf(severity);
            } catch (IllegalArgumentException e) {
                errors.add(new FieldError("severity", "Criticite inconnue (LOW, MEDIUM, HIGH ou CRITICAL)."));
            }
        }
    }

    private void validateThreshold(List<FieldError> errors, RuleSettings s, Map<String, RuleBounds> bounds) {
        List<RuleSettings.Condition> conditions = s.conditionsOrEmpty();
        if (conditions.size() != 1) {
            errors.add(new FieldError("settings.conditions", "Une regle de seuil comporte exactement une condition."));
        }
        conditions(errors, conditions, bounds, false, true);
        requirePersistence(errors, s, conditions, bounds);
    }

    private void validateMulti(List<FieldError> errors, RuleSettings s, Map<String, RuleBounds> bounds) {
        List<RuleSettings.Condition> conditions = s.conditionsOrEmpty();
        if (conditions.size() < 2 || conditions.size() > MAX_CONDITIONS) {
            errors.add(new FieldError("settings.conditions",
                    "Une regle multicritere comporte entre 2 et " + MAX_CONDITIONS + " conditions."));
        }
        if (s.operator() == null) {
            errors.add(new FieldError("settings.operator", "L'operateur (AND ou OR) est obligatoire."));
        }
        conditions(errors, conditions, bounds, true, true);
        requirePersistence(errors, s, conditions, bounds);
    }

    private void validateSilence(List<FieldError> errors, RuleSettings s) {
        if (s.silenceSeconds() == null) {
            errors.add(new FieldError("settings.silenceSeconds", "La duree de silence est obligatoire."));
        } else {
            duration(errors, "settings.silenceSeconds", s.silenceSeconds(), 1);
        }
        if (!s.conditionsOrEmpty().isEmpty()) {
            errors.add(new FieldError("settings.conditions", "Une regle de silence n'a pas de condition de valeur."));
        }
    }

    private void validateAssetState(List<FieldError> errors, RuleSettings s) {
        if (s.assetState() == null || !ASSET_STATES.contains(s.assetState())) {
            errors.add(new FieldError("settings.assetState", "L'etat surveille doit etre FAULT ou NORMAL."));
        }
        if (s.persistenceSeconds() == null) {
            errors.add(new FieldError("settings.persistenceSeconds", "La temporisation est obligatoire (0 pour aucune)."));
        }
        if (!s.conditionsOrEmpty().isEmpty()) {
            errors.add(new FieldError("settings.conditions", "Une regle d'etat d'actif n'a pas de condition de valeur."));
        }
    }

    private void validateVariation(List<FieldError> errors, RuleSettings s, Map<String, RuleBounds> bounds) {
        List<RuleSettings.Condition> conditions = s.conditionsOrEmpty();
        if (conditions.size() != 1) {
            errors.add(new FieldError("settings.conditions", "Une regle de variation comporte exactement une condition."));
        }
        conditions(errors, conditions, bounds, false, false);
        if (s.windowSeconds() == null) {
            errors.add(new FieldError("settings.windowSeconds", "La fenetre de calcul de la pente est obligatoire."));
        }
        // La valeur est une pente : elle peut etre negative et ne doit pas depasser l'amplitude de la grandeur.
        for (int i = 0; i < conditions.size(); i++) {
            RuleSettings.Condition c = conditions.get(i);
            RuleBounds b = c.quantity() == null ? null : bounds.get(c.quantity());
            if (b != null && c.value() != null && Double.isFinite(c.value())) {
                double span = b.maxValue - b.minValue;
                if (Math.abs(c.value()) > span) {
                    errors.add(new FieldError("settings.conditions[" + i + "].value",
                            "La pente doit rester comprise entre -" + span + " et " + span + " " + unit(b) + "."));
                }
            }
        }
    }

    private void validateBaseline(List<FieldError> errors, RuleSettings s, Map<String, RuleBounds> bounds) {
        List<RuleSettings.Condition> conditions = s.conditionsOrEmpty();
        if (conditions.size() != 1) {
            errors.add(new FieldError("settings.conditions", "Une regle de ligne de base comporte exactement une condition."));
        }
        conditions(errors, conditions, bounds, false, false);
        if (s.windowSeconds() == null) {
            errors.add(new FieldError("settings.windowSeconds", "La fenetre de reference de la ligne de base est obligatoire."));
        }
        for (int i = 0; i < conditions.size(); i++) {
            RuleSettings.Condition c = conditions.get(i);
            if (c.value() != null && Double.isFinite(c.value()) && (c.value() <= 0 || c.value() > MAX_DEVIATIONS)) {
                errors.add(new FieldError("settings.conditions[" + i + "].value",
                        "L'ecart doit etre compris entre 0 (exclu) et " + MAX_DEVIATIONS + " ecarts-types."));
            }
        }
    }

    /**
     * Controle commun des conditions.
     *
     * @param requireWindow  fenetre propre a chaque condition obligatoire (multicritere)
     * @param absoluteValues la valeur est un niveau de la grandeur : elle doit rester dans ses bornes de surete
     *                       (faux pour une pente ou un ecart a la ligne de base, controles a part)
     */
    private void conditions(List<FieldError> errors, List<RuleSettings.Condition> conditions,
                            Map<String, RuleBounds> bounds, boolean requireWindow, boolean absoluteValues) {
        for (int i = 0; i < conditions.size(); i++) {
            RuleSettings.Condition c = conditions.get(i);
            String p = "settings.conditions[" + i + "].";
            if (c == null) {
                errors.add(new FieldError(p.substring(0, p.length() - 1), "Condition vide."));
                continue;
            }
            RuleBounds b = null;
            if (c.quantity() == null || !QUANTITIES.contains(c.quantity())) {
                errors.add(new FieldError(p + "quantity", "La grandeur doit etre PRESSURE, FLOW ou LEVEL."));
            } else {
                b = bounds.get(c.quantity());
            }
            if (c.comparator() == null || !COMPARATORS.contains(c.comparator())) {
                errors.add(new FieldError(p + "comparator", "Le comparateur doit etre LT, LTE, GT ou GTE."));
            }
            if (c.aggregate() != null && !AGGREGATES.contains(c.aggregate())) {
                errors.add(new FieldError(p + "aggregate", "L'agregat doit etre AVG, MIN, MAX ou LAST."));
            }
            if (c.value() == null || !Double.isFinite(c.value())) {
                errors.add(new FieldError(p + "value", "La valeur est obligatoire et doit etre un nombre."));
            } else if (b != null && absoluteValues && (c.value() < b.minValue || c.value() > b.maxValue)) {
                errors.add(new FieldError(p + "value", "La valeur doit etre comprise entre " + b.minValue + " et "
                        + b.maxValue + " " + unit(b) + " (bornes de surete)."));
            }
            if (c.windowSeconds() == null) {
                if (requireWindow) {
                    errors.add(new FieldError(p + "windowSeconds", "La fenetre de la condition est obligatoire."));
                }
            } else {
                duration(errors, p + "windowSeconds", c.windowSeconds(), 1);
            }
            duration(errors, p + "persistenceSeconds", c.persistenceSeconds(), 0);
            if (c.minimumSamples() != null && (c.minimumSamples() < 1 || c.minimumSamples() > MAX_MINIMUM_SAMPLES)) {
                errors.add(new FieldError(p + "minimumSamples",
                        "Le nombre minimal de mesures doit etre compris entre 1 et " + MAX_MINIMUM_SAMPLES + "."));
            }
        }
    }

    private void requirePersistence(List<FieldError> errors, RuleSettings s, List<RuleSettings.Condition> conditions,
                                    Map<String, RuleBounds> bounds) {
        if (s.persistenceSeconds() == null) {
            errors.add(new FieldError("settings.persistenceSeconds", "La persistance est obligatoire."));
            return;
        }
        long floor = 0;
        for (RuleSettings.Condition c : conditions) {
            if (c != null && c.quantity() != null && bounds.containsKey(c.quantity())) {
                floor = Math.max(floor, bounds.get(c.quantity()).minDurationSeconds);
            }
        }
        // La persistance propre a une condition compte aussi : c'est ainsi que le moteur exprime la fuite probable
        // (pression basse pendant N secondes, persistance de la regle nulle).
        long effective = s.persistenceSeconds();
        for (RuleSettings.Condition c : conditions) {
            if (c != null && c.persistenceSeconds() != null) {
                effective = Math.max(effective, c.persistenceSeconds());
            }
        }
        if (effective < floor) {
            errors.add(new FieldError("settings.persistenceSeconds",
                    "La persistance doit etre d'au moins " + floor + " s (borne de surete)."));
        }
    }

    private void duration(List<FieldError> errors, String field, Long value, long min) {
        if (value == null) {
            return;
        }
        if (value < min || value > maxDurationSeconds) {
            errors.add(new FieldError(field, "La duree doit etre comprise entre " + min + " et " + maxDurationSeconds + " secondes."));
        }
    }

    private static String unit(RuleBounds b) {
        return b.unit == null ? "" : b.unit;
    }
}
