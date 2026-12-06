package ma.aquaops.detection.ruleadmin;

import java.util.List;

/**
 * Parametres modifiables d'une regle (contrat C1). Purement declaratifs : aucune expression executable.
 * Les champs inutiles pour un type de regle restent nuls.
 *
 * @param operator           ET / OU entre les conditions (AND, OR) ; obligatoire pour MULTI_CRITERIA
 * @param conditions         conditions sur les grandeurs (PRESSURE, FLOW, LEVEL)
 * @param windowSeconds      fenetre commune d'evaluation (secondes)
 * @param persistenceSeconds duree pendant laquelle la condition doit rester vraie avant l'anomalie
 * @param cooldownSeconds    delai de refroidissement apres un retour a la normale
 * @param hysteresisPercent  ecart (en % du seuil) entre seuil de declenchement et seuil de retour
 * @param minSensors         quorum : nombre minimal de capteurs de la zone concernes
 * @param silenceSeconds     duree sans mesure (type SILENCE)
 * @param assetState         etat surveille (type ASSET_STATE), par exemple FAULT
 */
public record RuleSettings(
        String operator,
        List<Condition> conditions,
        Long windowSeconds,
        Long persistenceSeconds,
        Long cooldownSeconds,
        Double hysteresisPercent,
        Integer minSensors,
        Long silenceSeconds,
        String assetState) {

    /**
     * Une condition : {@code agregat(grandeur, fenetre) comparateur valeur}.
     *
     * @param quantity   PRESSURE, FLOW ou LEVEL
     * @param comparator LT, LTE, GT ou GTE
     * @param value      seuil (pente maximale pour VARIATION, ecarts-types pour BASELINE_DEVIATION)
     * @param aggregate  AVG, MIN, MAX ou LAST (AVG par defaut)
     * @param windowSeconds fenetre propre a la condition (facultative sauf MULTI_CRITERIA)
     */
    public record Condition(String quantity, String comparator, Double value, String aggregate, Long windowSeconds) {
    }

    public List<Condition> conditionsOrEmpty() {
        return conditions == null ? List.of() : conditions;
    }
}
