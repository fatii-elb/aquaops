package ma.aquaops.simulator.scenario;

/**
 * Types de mesure, valeurs exactes du contrat contracts/events/sensor-readings.v1.json.
 */
public enum ReadingType {
    PRESSURE,
    FLOW,
    LEVEL,
    PUMP_STATE,
    /** Qualite de l'eau : potentiel hydrogene (sans unite, note "pH"). */
    PH,
    /** Qualite de l'eau : turbidite en NTU. */
    TURBIDITY,
    /** Qualite de l'eau : chlore libre residuel en mg/L. */
    CHLORINE
}
