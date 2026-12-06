package ma.aquaops.incidents.stats;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import ma.aquaops.incidents.incident.Priority;
import ma.aquaops.incidents.state.IncidentStatus;
import ma.aquaops.incidents.stats.IncidentDashboardStats.DayCount;
import ma.aquaops.incidents.stats.IncidentDashboardStats.RecentIncident;
import ma.aquaops.incidents.stats.IncidentDashboardStats.ZoneCount;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * T-10 : agregats calcules par PostgreSQL (GROUP BY, COUNT, AVG) : aucune liste complete d'incidents
 * n'est chargee en memoire. Lecture seule : aucune requete d'ecriture dans ce paquet.
 * Les valeurs saisies par l'appelant passent toujours en parametres nommes, jamais dans le texte SQL.
 */
@Repository
@Transactional(readOnly = true)
public class IncidentStatsRepository {

    static final String ACTIVE = "('OPEN','CONFIRMED','ASSIGNED','IN_PROGRESS')";
    private static final int RECENT_LIMIT = 5;

    private final NamedParameterJdbcTemplate jdbc;

    public IncidentStatsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public IncidentDashboardStats compute(IncidentStatsFilter f) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String common = commonWhere(f, p);
        String period = common + periodWhere(f, p);

        Map<String, Long> byStatus = zeros(IncidentStatus.values());
        jdbc.query("SELECT i.status, COUNT(*) AS n FROM incidents i WHERE " + period + " GROUP BY i.status", p,
                rs -> { byStatus.put(rs.getString("status"), rs.getLong("n")); });

        Map<String, Long> byPriority = zeros(Priority.values());
        jdbc.query("SELECT i.priority, COUNT(*) AS n FROM incidents i WHERE " + period + " GROUP BY i.priority", p,
                rs -> { byPriority.put(rs.getString("priority"), rs.getLong("n")); });

        long total = byStatus.values().stream().mapToLong(Long::longValue).sum();
        long resolved = byStatus.get("RESOLVED") + byStatus.get("CLOSED");

        // Etat courant : pas de filtre de periode.
        Map<String, Object> current = jdbc.queryForMap(
                "SELECT COUNT(*) AS open,"
                        + " COUNT(*) FILTER (WHERE i.priority = 'CRITICAL') AS open_critical,"
                        + " COUNT(*) FILTER (WHERE i.assignee IS NULL OR btrim(i.assignee) = '') AS unassigned"
                        + " FROM incidents i WHERE " + common + " AND i.status IN " + ACTIVE, p);

        List<ZoneCount> byZone = jdbc.query(
                "SELECT i.zone_id,"
                        + " COUNT(*) FILTER (WHERE " + periodOnly(f) + ") AS total,"
                        + " COUNT(*) FILTER (WHERE i.status IN " + ACTIVE + ") AS open,"
                        + " COUNT(*) FILTER (WHERE i.status IN " + ACTIVE + " AND i.priority = 'CRITICAL') AS open_critical"
                        + " FROM incidents i WHERE " + common
                        + " GROUP BY i.zone_id ORDER BY i.zone_id", p,
                (rs, n) -> new ZoneCount(rs.getLong("zone_id"), rs.getLong("total"), rs.getLong("open"),
                        rs.getLong("open_critical")));

        List<DayCount> byDay = jdbc.query(
                "SELECT CAST(date_trunc('day', i.created_at AT TIME ZONE 'UTC') AS date) AS day, COUNT(*) AS n"
                        + " FROM incidents i WHERE " + period + " GROUP BY 1 ORDER BY 1", p,
                (rs, n) -> new DayCount(rs.getObject("day", LocalDate.class), rs.getLong("n")));

        // Temps moyen de resolution : creation -> premier RESOLVED de l'historique, calcule par la base.
        Number mean = jdbc.queryForObject(
                "SELECT ROUND(AVG(EXTRACT(EPOCH FROM (h.first_resolved - i.created_at)))) FROM incidents i"
                        + " JOIN (SELECT incident_id, MIN(occurred_at) AS first_resolved FROM incident_history"
                        + "       WHERE to_status = 'RESOLVED' GROUP BY incident_id) h ON h.incident_id = i.id"
                        + " WHERE " + period + " AND h.first_resolved >= i.created_at", p, Number.class);

        List<RecentIncident> recent = jdbc.query(
                "SELECT i.id, i.zone_id, i.sensor_id, i.type, i.priority, i.status, i.assignee, i.created_at"
                        + " FROM incidents i WHERE " + period + " ORDER BY i.created_at DESC, i.id DESC LIMIT "
                        + RECENT_LIMIT, p,
                (rs, n) -> new RecentIncident(rs.getLong("id"), rs.getLong("zone_id"), rs.getString("sensor_id"),
                        rs.getString("type"), rs.getString("priority"), rs.getString("status"),
                        rs.getString("assignee"), toInstant(rs.getTimestamp("created_at"))));

        return new IncidentDashboardStats(total, asLong(current.get("open")), asLong(current.get("open_critical")),
                asLong(current.get("unassigned")), resolved, mean == null ? null : mean.longValue(),
                byStatus, byPriority, byZone, byDay, recent);
    }

    private static String commonWhere(IncidentStatsFilter f, MapSqlParameterSource p) {
        List<String> parts = new ArrayList<>();
        parts.add("1 = 1");
        if (f.zoneId() != null) {
            parts.add("i.zone_id = :zoneId");
            p.addValue("zoneId", f.zoneId());
        }
        if (f.type() != null) {
            parts.add("i.type = :type");
            p.addValue("type", f.type());
        }
        if (f.priority() != null) {
            parts.add("i.priority = :priority");
            p.addValue("priority", f.priority());
        }
        return String.join(" AND ", parts);
    }

    private static String periodWhere(IncidentStatsFilter f, MapSqlParameterSource p) {
        if (f.from() != null) {
            p.addValue("from", Timestamp.from(f.from()));
        }
        if (f.to() != null) {
            p.addValue("to", Timestamp.from(f.to()));
        }
        return " AND " + periodOnly(f);
    }

    /** Condition de periode seule (les parametres :from et :to sont ajoutes par periodWhere). */
    private static String periodOnly(IncidentStatsFilter f) {
        List<String> parts = new ArrayList<>();
        parts.add("TRUE");
        if (f.from() != null) {
            parts.add("i.created_at >= :from");
        }
        if (f.to() != null) {
            parts.add("i.created_at <= :to");
        }
        return String.join(" AND ", parts);
    }

    private static Map<String, Long> zeros(Enum<?>[] values) {
        Map<String, Long> map = new LinkedHashMap<>();
        for (Enum<?> v : values) {
            map.put(v.name(), 0L);
        }
        return map;
    }

    private static long asLong(Object o) {
        return o == null ? 0L : ((Number) o).longValue();
    }

    private static Instant toInstant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
