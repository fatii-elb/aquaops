package ma.aquaops.notifications.center;

import java.time.Instant;
import java.util.List;

/**
 * Filtres de la liste. Tous facultatifs et combinables (ET).
 * severity accepte UNKNOWN pour « criticite non precisee ».
 */
public record NotificationQuery(
    String q,
    List<String> types,
    String category,
    List<String> severities,
    Boolean read,
    Integer zoneId,
    Integer incidentId,
    Instant from,
    Instant to) {

    public static NotificationQuery none() {
        return new NotificationQuery(null, List.of(), null, List.of(), null, null, null, null, null);
    }
}
