package ma.aquaops.telemetry.stats;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * T-10 (paquet « stats », lecture seule, ajoute par E3) : requetes PostgreSQL du Dashboard.
 * Les valeurs de l'appelant passent toujours en parametres nommes.
 */
@Repository
@Transactional(readOnly = true)
public class ReadingStatsRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ReadingStatsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Derniere mesure de chaque capteur. Parcours « saut d'index » (CTE recursive) sur idx_readings_sensor_time :
     * une lecture d'index par capteur, sans parcourir toute la table des mesures.
     */
    public List<LatestReading> latest(Long zoneId) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String zone = "";
        if (zoneId != null) {
            zone = " AND l.zone_id = :zoneId";
            p.addValue("zoneId", zoneId);
        }
        String sql = "WITH RECURSIVE s(sensor_id) AS ("
                + "  (SELECT sensor_id FROM readings ORDER BY sensor_id LIMIT 1)"
                + "  UNION ALL"
                + "  SELECT (SELECT r.sensor_id FROM readings r WHERE r.sensor_id > s.sensor_id"
                + "          ORDER BY r.sensor_id LIMIT 1) FROM s WHERE s.sensor_id IS NOT NULL)"
                + " SELECT l.sensor_id, l.zone_id, l.type, l.measure_value, l.unit, l.pump_state, l.measured_at"
                + " FROM s CROSS JOIN LATERAL (SELECT * FROM readings r WHERE r.sensor_id = s.sensor_id"
                + "        ORDER BY r.measured_at DESC, r.id DESC LIMIT 1) l"
                + " WHERE s.sensor_id IS NOT NULL" + zone + " ORDER BY l.sensor_id";
        return jdbc.query(sql, p, (rs, n) -> new LatestReading(rs.getLong("sensor_id"), rs.getLong("zone_id"),
                rs.getString("type"), (Double) rs.getObject("measure_value", Double.class), rs.getString("unit"),
                rs.getString("pump_state"), rs.getTimestamp("measured_at").toInstant()));
    }

    /** Serie agregee par tranches de stepSeconds a partir de from (date_bin, PostgreSQL 14+). to est exclu. */
    public List<ReadingSeries.Point> series(String type, Long zoneId, Long sensorId, Instant from, Instant to,
                                            long stepSeconds) {
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("type", type)
                .addValue("from", Timestamp.from(from))
                .addValue("to", Timestamp.from(to))
                .addValue("step", (double) stepSeconds);
        StringBuilder where = new StringBuilder(
                "r.type = :type AND r.measured_at >= :from AND r.measured_at < :to AND r.measure_value IS NOT NULL");
        if (zoneId != null) {
            where.append(" AND r.zone_id = :zoneId");
            p.addValue("zoneId", zoneId);
        }
        if (sensorId != null) {
            where.append(" AND r.sensor_id = :sensorId");
            p.addValue("sensorId", sensorId);
        }
        String sql = "SELECT date_bin(make_interval(secs => CAST(:step AS double precision)), r.measured_at,"
                + "                CAST(:from AS timestamptz)) AS t,"
                + " AVG(r.measure_value) AS avg, MIN(r.measure_value) AS min, MAX(r.measure_value) AS max,"
                + " COUNT(*) AS n FROM readings r WHERE " + where + " GROUP BY 1 ORDER BY 1";
        return jdbc.query(sql, p, (rs, n) -> new ReadingSeries.Point(rs.getTimestamp("t").toInstant(),
                rs.getDouble("avg"), rs.getDouble("min"), rs.getDouble("max"), rs.getLong("n")));
    }
}
