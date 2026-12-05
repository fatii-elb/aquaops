package ma.aquaops.incidents.stats;

import java.time.Instant;

/** Filtres du Dashboard (tous facultatifs). La periode porte sur la date de creation. */
public record IncidentStatsFilter(Long zoneId, String type, String priority, Instant from, Instant to) {
}
