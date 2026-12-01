package ma.aquaops.detection.ruleadmin;

/** Une difference entre deux versions : champ, valeur avant, valeur apres (texte vide = absent). */
public record FieldChange(String field, String before, String after) {
}
