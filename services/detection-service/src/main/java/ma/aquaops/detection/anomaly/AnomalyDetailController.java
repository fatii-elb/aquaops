package ma.aquaops.detection.anomaly;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/**
 * T-14 : fiche detaillee et statistiques des anomalies. Lecture seule, ouverte aux quatre roles
 * (SecurityConfig couvre deja /api/detection/anomalies/**). La liste reste dans AnomalyController.
 */
@RestController
@RequestMapping("/api/detection/anomalies")
public class AnomalyDetailController {

    /** Anomalie avec la regle qui l'a produite et les mesures qui ont justifie la detection. */
    public record AnomalyDetailView(String id, String type, Integer zoneId, Integer sensorId, String severity,
                                    String status, Instant measuredAt, Instant detectedAt, Instant resolvedAt,
                                    String ruleId, Integer ruleVersion, Map<String, Object> evidence) {
    }

    /** Compteurs : open = anomalies ouvertes, avec leur repartition par type et par gravite. */
    public record AnomalyStats(long total, long open, long resolved,
                               Map<String, Long> openByType, Map<String, Long> openBySeverity) {
    }

    private final StoredAnomalyRepository repository;
    private final JsonMapper jsonMapper;

    public AnomalyDetailController(StoredAnomalyRepository repository, JsonMapper jsonMapper) {
        this.repository = repository;
        this.jsonMapper = jsonMapper;
    }

    @GetMapping("/{id}")
    public AnomalyDetailView detail(@PathVariable("id") String id) {
        StoredAnomaly a = repository.findByAnomalyId(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "anomalie inconnue : " + id));
        return new AnomalyDetailView(a.anomalyId, a.type, a.zoneId, a.sensorId, Severity.forType(a.type).name(),
                a.status.name(), a.measuredAt, a.detectedAt, a.resolvedAt, a.ruleId, a.ruleVersion, evidenceOf(a));
    }

    @GetMapping("/stats")
    public AnomalyStats stats() {
        List<StoredAnomaly> open = repository.findByStatus(AnomalyStatus.OPEN);
        long resolved = repository.countByStatus(AnomalyStatus.RESOLVED);
        Map<String, Long> byType = new LinkedHashMap<>();
        Map<String, Long> bySeverity = new LinkedHashMap<>();
        for (StoredAnomaly a : open) {
            byType.merge(a.type, 1L, Long::sum);
            bySeverity.merge(Severity.forType(a.type).name(), 1L, Long::sum);
        }
        return new AnomalyStats(open.size() + resolved, open.size(), resolved, byType, bySeverity);
    }

    /** Preuves enregistrees sous forme de JSON ; un contenu absent ou illisible donne une liste vide. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> evidenceOf(StoredAnomaly a) {
        if (a.evidenceJson == null || a.evidenceJson.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> parsed = jsonMapper.readValue(a.evidenceJson, Map.class);
            return parsed == null ? Map.of() : parsed;
        } catch (RuntimeException unreadable) {
            return Map.of();
        }
    }
}
