package ma.aquaops.incidents.incident;

import java.time.Instant;
import java.util.List;
import ma.aquaops.incidents.history.IncidentHistoryRecorder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** T-13 : statistiques des incidents, sur une periode facultative (date de creation, bornes incluses). */
@Service
public class IncidentStatsService {

    private final IncidentRepository repository;
    private final IncidentHistoryRecorder history;

    public IncidentStatsService(IncidentRepository repository, IncidentHistoryRecorder history) {
        this.repository = repository;
        this.history = history;
    }

    @Transactional(readOnly = true)
    public IncidentStats stats(Instant from, Instant to) {
        List<Incident> incidents = repository.findAll().stream()
                .filter(i -> from == null || !i.getCreatedAt().isBefore(from))
                .filter(i -> to == null || !i.getCreatedAt().isAfter(to))
                .toList();
        return IncidentStats.compute(incidents, history.firstResolvedAtByIncident());
    }
}
