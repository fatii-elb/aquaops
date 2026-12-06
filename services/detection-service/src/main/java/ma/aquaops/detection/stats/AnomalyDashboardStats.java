package ma.aquaops.detection.stats;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * T-10 (paquet « stats », lecture seule, ajoute par E3) : agregats des anomalies pour le Dashboard.
 *
 *  - « etat courant » : open, byZone.open / openCritical, silentSensorIds (anomalies OPEN, quelle que soit la periode) ;
 *  - « sur la periode » : total, resolved, byType, bySeverity, byStatus, byDay, byZone.total
 *    (anomalies detectees entre from et to, bornes incluses).
 * Les filtres zone, type et gravite s'appliquent partout (sauf silentSensorIds : zone seulement).
 * La gravite est celle de l'API de consultation : Severity.forType(type).
 */
public record AnomalyDashboardStats(
        long total,
        long open,
        long resolved,
        Map<String, Long> byType,
        Map<String, Long> bySeverity,
        Map<String, Long> byStatus,
        List<ZoneCount> byZone,
        List<DayCount> byDay,
        List<Integer> silentSensorIds) {

    /** total : detectees sur la periode ; open / openCritical : ouvertes a l'instant (critique = CRITICAL ou HIGH). */
    public record ZoneCount(int zoneId, long total, long open, long openCritical) {
    }

    /** Nombre d'anomalies detectees un jour donne (jour UTC). */
    public record DayCount(LocalDate day, long count) {
    }
}
