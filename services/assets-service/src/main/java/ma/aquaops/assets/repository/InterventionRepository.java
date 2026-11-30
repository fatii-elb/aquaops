package ma.aquaops.assets.repository;

import java.util.List;
import ma.aquaops.assets.model.Intervention;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface InterventionRepository extends JpaRepository<Intervention, Long>, JpaSpecificationExecutor<Intervention> {
    List<Intervention> findByIncidentId(Long incidentId);
}
