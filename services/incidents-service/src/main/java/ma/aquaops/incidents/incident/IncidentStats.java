package ma.aquaops.incidents.incident;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import ma.aquaops.incidents.state.IncidentStatus;

/**
 * T-13 : indicateurs de la page Incidents.
 * active = OPEN, CONFIRMED, ASSIGNED ou IN_PROGRESS ; critical et unassigned ne comptent que les actifs ;
 * resolved = RESOLVED ou CLOSED ; meanResolutionSeconds = creation jusqu'au premier RESOLVED (nul si aucun).
 */
public record IncidentStats(long total, long active, long critical, long unassigned, long resolved,
                            Long meanResolutionSeconds, Map<IncidentStatus, Long> byStatus,
                            Map<Priority, Long> byPriority) {

    private static final Set<IncidentStatus> ACTIVE = EnumSet.of(
            IncidentStatus.OPEN, IncidentStatus.CONFIRMED, IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS);

    public static IncidentStats compute(List<Incident> incidents, Map<Long, Instant> firstResolvedAt) {
        Map<IncidentStatus, Long> byStatus = new EnumMap<>(IncidentStatus.class);
        for (IncidentStatus s : IncidentStatus.values()) {
            byStatus.put(s, 0L);
        }
        Map<Priority, Long> byPriority = new EnumMap<>(Priority.class);
        for (Priority p : Priority.values()) {
            byPriority.put(p, 0L);
        }
        long active = 0;
        long critical = 0;
        long unassigned = 0;
        long resolved = 0;
        long sumSeconds = 0;
        long measured = 0;
        for (Incident i : incidents) {
            byStatus.merge(i.getStatus(), 1L, Long::sum);
            byPriority.merge(i.getPriority(), 1L, Long::sum);
            if (ACTIVE.contains(i.getStatus())) {
                active++;
                if (i.getPriority() == Priority.CRITICAL) {
                    critical++;
                }
                if (i.getAssignee() == null || i.getAssignee().isBlank()) {
                    unassigned++;
                }
            }
            if (i.getStatus() == IncidentStatus.RESOLVED || i.getStatus() == IncidentStatus.CLOSED) {
                resolved++;
            }
            Instant at = firstResolvedAt.get(i.getId());
            if (at != null && !at.isBefore(i.getCreatedAt())) {
                sumSeconds += Duration.between(i.getCreatedAt(), at).getSeconds();
                measured++;
            }
        }
        Long mean = measured == 0 ? null : Long.valueOf(Math.round((double) sumSeconds / measured));
        return new IncidentStats(incidents.size(), active, critical, unassigned, resolved, mean,
                byStatus, byPriority);
    }
}
