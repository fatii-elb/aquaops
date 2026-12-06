package ma.aquaops.incidents.stats;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * T-10 (paquet « stats », lecture seule, ajoute par E3) : agregats des incidents pour le Dashboard.
 *
 * Deux familles de compteurs :
 *  - « etat courant » (open, openCritical, unassigned, byZone.open/openCritical) : incidents actifs
 *    aujourd'hui, quelle que soit la periode ;
 *  - « sur la periode » (total, resolved, byStatus, byPriority, byDay, byZone.total, meanResolutionSeconds) :
 *    incidents crees entre from et to (bornes incluses).
 * Les filtres zone, type et priorite s'appliquent aux deux familles.
 * Actif = OPEN, CONFIRMED, ASSIGNED ou IN_PROGRESS (meme definition que la page Incidents, T-13).
 * meanResolutionSeconds : creation jusqu'au premier passage a RESOLVED (historique), nul si aucun incident resolu.
 */
public record IncidentDashboardStats(
        long total,
        long open,
        long openCritical,
        long unassigned,
        long resolved,
        Long meanResolutionSeconds,
        Map<String, Long> byStatus,
        Map<String, Long> byPriority,
        List<ZoneCount> byZone,
        List<DayCount> byDay,
        List<RecentIncident> recent) {

    /** Compteurs d'une zone : total sur la periode, actifs et actifs critiques a l'instant. */
    public record ZoneCount(long zoneId, long total, long open, long openCritical) {
    }

    /** Nombre d'incidents crees un jour donne (jour UTC). */
    public record DayCount(LocalDate day, long count) {
    }

    /** Incident recent, pour la liste du Dashboard (lien vers /incidents/{id}). */
    public record RecentIncident(long id, long zoneId, String sensorId, String type, String priority,
                                 String status, String assignee, Instant createdAt) {
    }
}
