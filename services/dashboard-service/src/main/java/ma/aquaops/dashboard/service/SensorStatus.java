package ma.aquaops.dashboard.service;

import java.time.Instant;

/**
 * Etat d'un capteur (GET /api/dashboard/sensors). state : ACTIF, SILENCIEUX (pas de mesure depuis
 * dashboard.silence-seconds, aucune mesure, ou anomalie SENSOR_SILENT ouverte) ou INCONNU (telemetrie indisponible).
 */
public record SensorStatus(long id, String name, String type, long zoneId, String state, Double value, String unit,
                           String pumpState, Instant measuredAt) {
}
