package ma.aquaops.dashboard.client;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Contrats des reponses lues dans les autres services (T-10). Seuls les champs utiles sont declares :
 * un champ ajoute plus tard par un service est ignore.
 */
public final class Downstream {

    private Downstream() {
    }

    /** GET /api/assets/zones */
    public record Zone(long id, String name) {
    }

    /** GET /api/assets/sensors (assetType et assetId : equipement porteur, ex. TANK 1 pour un capteur de niveau). */
    public record Sensor(long id, String name, String type, long zoneId, String assetType, Long assetId) {
        public Sensor(long id, String name, String type, long zoneId) {
            this(id, name, type, zoneId, null, null);
        }
    }

    /** GET /api/assets/tanks (heightM : hauteur utile, facultative). */
    public record Tank(long id, String name, long zoneId, Double capacityM3, Double heightM) {
    }

    /** GET /api/incidents/stats/dashboard */
    public record IncidentStats(long total, long open, long openCritical, long unassigned, long resolved,
                                Long meanResolutionSeconds, Map<String, Long> byStatus, Map<String, Long> byPriority,
                                List<ZoneCount> byZone, List<DayCount> byDay, List<RecentIncident> recent) {
    }

    public record RecentIncident(long id, long zoneId, String sensorId, String type, String priority, String status,
                                 String assignee, Instant createdAt) {
    }

    /** GET /api/detection/anomalies/stats/dashboard */
    public record AnomalyStats(long total, long open, long resolved, Map<String, Long> byType,
                               Map<String, Long> bySeverity, Map<String, Long> byStatus, List<ZoneCount> byZone,
                               List<DayCount> byDay, List<Long> silentSensorIds) {
    }

    /** Compteurs d'une zone (incidents ou anomalies) : total sur la periode, ouverts et critiques a l'instant. */
    public record ZoneCount(long zoneId, long total, long open, long openCritical) {
    }

    public record DayCount(LocalDate day, long count) {
    }

    /** GET /api/telemetry/stats/latest */
    public record LatestReading(long sensorId, long zoneId, String type, Double value, String unit, String pumpState,
                                Instant measuredAt) {
    }

    /** GET /api/telemetry/stats/series */
    public record Series(String type, Long zoneId, Long sensorId, Instant from, Instant to, long stepSeconds,
                         List<Point> points) {
    }

    public record Point(Instant t, double avg, double min, double max, long count) {
    }
}
