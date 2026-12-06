package ma.aquaops.dashboard.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import ma.aquaops.dashboard.client.Downstream;

/**
 * Reponse de GET /api/dashboard/overview (contrat T-10, exemples dans le README du service).
 * Un compteur nul (null) signifie « source indisponible », jamais zero : voir sources.
 */
public record DashboardOverview(
        Instant generatedAt,
        DashboardFilter filters,
        Kpis kpis,
        IncidentSection incidents,
        AnomalySection anomalies,
        List<ZoneStatus> zones,
        Map<String, SourceStatus> sources) {

    /** Indicateurs du bandeau. Etat courant, sauf meanResolutionSeconds (incidents crees sur la periode). */
    public record Kpis(Long openIncidents, Long criticalIncidents, Long unassignedIncidents,
                       Long meanResolutionSeconds, Long openAnomalies, Integer activeSensors,
                       Integer silentSensors, Integer totalSensors, Map<String, Integer> zonesByState) {
    }

    /** Statistiques des incidents crees sur la periode ; null si le service des incidents ne repond pas. */
    public record IncidentSection(long total, long resolved, Map<String, Long> byStatus, Map<String, Long> byPriority,
                                  List<Downstream.DayCount> byDay, List<Downstream.RecentIncident> recent) {
    }

    /** Statistiques des anomalies detectees sur la periode ; null si la detection ne repond pas. */
    public record AnomalySection(long total, long resolved, Map<String, Long> byType, Map<String, Long> bySeverity,
                                 List<Downstream.DayCount> byDay) {
    }

    /**
     * Etat d'une zone : CRITIQUE (incident critique ou anomalie critique/haute ouverts), ALERTE (autre incident ou
     * anomalie ouverts, ou capteur silencieux), NORMAL sinon. Valeurs : derniere mesure, cas le plus defavorable
     * quand la zone a plusieurs capteurs du meme type (pression et niveau les plus bas, debit le plus haut).
     */
    public record ZoneStatus(long id, String name, String state, long openIncidents, long criticalIncidents,
                             long openAnomalies, int sensorsTotal, int sensorsActive, int sensorsSilent,
                             Double pressureBar, Double flowM3h, Double levelM, String pumpState, Instant updatedAt) {
    }

    /** UP : la source a repondu ; DOWN : erreur ou delai depasse (message court, sans detail interne). */
    public record SourceStatus(String status, String message) {
        public static final SourceStatus UP = new SourceStatus("UP", null);

        public static SourceStatus down(String message) {
            return new SourceStatus("DOWN", message);
        }
    }
}
