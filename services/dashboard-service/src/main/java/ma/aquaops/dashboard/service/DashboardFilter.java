package ma.aquaops.dashboard.service;

import java.time.Instant;

/**
 * Filtres communs a tous les widgets (T-10) : zone, periode, type d'evenement (LEAK_SUSPECTED, PUMP_FAULT,
 * SENSOR_SILENT, LOW_LEVEL...) et criticite (LOW, MEDIUM, HIGH, CRITICAL : priorite des incidents,
 * gravite des anomalies). from et to sont toujours renseignes (valeurs par defaut appliquees par le service).
 */
public record DashboardFilter(Long zoneId, String type, String severity, Instant from, Instant to) {
}
