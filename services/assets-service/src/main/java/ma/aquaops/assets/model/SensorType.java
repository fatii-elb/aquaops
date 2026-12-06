package ma.aquaops.assets.model;

public enum SensorType {
    PRESSURE, FLOW, LEVEL, PUMP_STATE,
    /** Qualite de l'eau : pH, turbidite (NTU), chlore libre (mg/L). */
    PH, TURBIDITY, CHLORINE
}
