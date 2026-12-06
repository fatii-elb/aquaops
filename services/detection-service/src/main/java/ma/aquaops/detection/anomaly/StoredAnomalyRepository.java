package ma.aquaops.detection.anomaly;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface StoredAnomalyRepository
        extends JpaRepository<StoredAnomaly, Long>, JpaSpecificationExecutor<StoredAnomaly> {

    boolean existsByAnomalyId(String anomalyId);

    boolean existsByDedupKeyAndStatus(String dedupKey, AnomalyStatus status);

    List<StoredAnomaly> findByDedupKeyAndStatus(String dedupKey, AnomalyStatus status);

    /** T-14 : fiche detaillee d'une anomalie par son identifiant public (celui de l'evenement Kafka). */
    Optional<StoredAnomaly> findByAnomalyId(String anomalyId);

    /** T-14 : anomalies d'un statut donne (statistiques). */
    List<StoredAnomaly> findByStatus(AnomalyStatus status);

    /** T-14 : nombre d'anomalies d'un statut donne (statistiques). */
    long countByStatus(AnomalyStatus status);
}
