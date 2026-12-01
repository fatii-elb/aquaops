package ma.aquaops.detection.ruleadmin;

/** Familles de regles de detection (voir le plan : seuil persistant, multicritere, silence, etat d'actif, variation, ligne de base). */
public enum RuleType {
    /** Une grandeur franchit un seuil pendant une duree minimale. */
    THRESHOLD,
    /** Deux conditions ou plus (ET/OU) sur des grandeurs de la meme zone. */
    MULTI_CRITERIA,
    /** Aucune mesure d'un capteur depuis une duree donnee. */
    SILENCE,
    /** Un etat d'actif (pompe en defaut) persiste au-dela d'une temporisation. */
    ASSET_STATE,
    /** Pente de la grandeur sur une fenetre. */
    VARIATION,
    /** Ecart a une ligne de base glissante de la zone. */
    BASELINE_DEVIATION
}
