package ma.aquaops.incidents.incident;

import java.time.Instant;
import java.util.Locale;
import ma.aquaops.incidents.state.IncidentStatus;

/** T-13 : criteres facultatifs de GET /api/incidents. Un critere nul est ignore. */
public record IncidentFilter(IncidentStatus status, Priority priority, Long zoneId, String assignee,
                             Boolean unassigned, Instant from, Instant to, String q) {

    public static IncidentFilter none() {
        return new IncidentFilter(null, null, null, null, null, null, null, null);
    }

    public boolean matches(Incident i) {
        if (status != null && i.getStatus() != status) {
            return false;
        }
        if (priority != null && i.getPriority() != priority) {
            return false;
        }
        if (zoneId != null && !zoneId.equals(i.getZoneId())) {
            return false;
        }
        boolean hasAssignee = i.getAssignee() != null && !i.getAssignee().isBlank();
        if (Boolean.TRUE.equals(unassigned) && hasAssignee) {
            return false;
        }
        if (Boolean.FALSE.equals(unassigned) && !hasAssignee) {
            return false;
        }
        if (assignee != null && !assignee.isBlank()
                && !(hasAssignee && i.getAssignee().equalsIgnoreCase(assignee.strip()))) {
            return false;
        }
        if (from != null && i.getCreatedAt().isBefore(from)) {
            return false;
        }
        if (to != null && i.getCreatedAt().isAfter(to)) {
            return false;
        }
        return q == null || q.isBlank() || textMatches(i, q.strip().toLowerCase(Locale.ROOT));
    }

    private static boolean textMatches(Incident i, String needle) {
        String haystack = String.join(" ",
                String.valueOf(i.getId()),
                String.valueOf(i.getType()),
                String.valueOf(i.getSensorId()),
                String.valueOf(i.getAnomalyId()),
                String.valueOf(i.getDescription()),
                String.valueOf(i.getAssignee())).toLowerCase(Locale.ROOT);
        return haystack.contains(needle);
    }
}
