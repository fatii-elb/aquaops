package ma.aquaops.detection.stats;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import ma.aquaops.detection.anomaly.AnomalyStatus;
import ma.aquaops.detection.anomaly.Severity;
import ma.aquaops.detection.anomaly.StoredAnomaly;
import ma.aquaops.detection.stats.AnomalyDashboardStats.DayCount;
import ma.aquaops.detection.stats.AnomalyDashboardStats.ZoneCount;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * T-10 : agregats des anomalies. Les comptes sont faits par la base (GROUP BY type, zone, statut) ;
 * seule la gravite, deduite du type, est appliquee ensuite sur les groupes (quelques lignes).
 * Le decoupage par jour lit uniquement (type, date de detection) sur la periode demandee.
 * Requetes JPQL : memes resultats sur PostgreSQL et sur H2 (tests).
 */
@Service
@Transactional(readOnly = true)
public class AnomalyStatsService {

    static final String SILENT = "SENSOR_SILENT";
    private static final Set<Severity> CRITICAL = EnumSet.of(Severity.CRITICAL, Severity.HIGH);

    private final EntityManager em;

    public AnomalyStatsService(EntityManager em) {
        this.em = em;
    }

    public AnomalyDashboardStats compute(AnomalyStatsFilter f) {
        Map<String, Long> byType = new TreeMap<>();
        Map<String, Long> bySeverity = new LinkedHashMap<>();
        for (Severity s : Severity.values()) {
            bySeverity.put(s.name(), 0L);
        }
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (AnomalyStatus s : AnomalyStatus.values()) {
            byStatus.put(s.name(), 0L);
        }
        Map<Integer, long[]> zones = new TreeMap<>(); // [total, open, openCritical]

        // 1. Sur la periode : comptes par type, zone et statut.
        for (Object[] row : grouped("SELECT a.type, a.zoneId, a.status, COUNT(a) FROM StoredAnomaly a WHERE "
                + where(f, true) + " GROUP BY a.type, a.zoneId, a.status", f, true)) {
            String type = (String) row[0];
            if (!keep(f, type)) {
                continue;
            }
            long n = (Long) row[3];
            byType.merge(type, n, Long::sum);
            bySeverity.merge(Severity.forType(type).name(), n, Long::sum);
            byStatus.merge(((AnomalyStatus) row[2]).name(), n, Long::sum);
            zones.computeIfAbsent((Integer) row[1], z -> new long[3])[0] += n;
        }

        // 2. Etat courant : anomalies ouvertes, sans filtre de periode.
        long open = 0;
        for (Object[] row : grouped("SELECT a.type, a.zoneId, COUNT(a) FROM StoredAnomaly a WHERE "
                + where(f, false) + " AND a.status = :open GROUP BY a.type, a.zoneId", f, false)) {
            String type = (String) row[0];
            if (!keep(f, type)) {
                continue;
            }
            long n = (Long) row[2];
            open += n;
            long[] z = zones.computeIfAbsent((Integer) row[1], k -> new long[3]);
            z[1] += n;
            if (CRITICAL.contains(Severity.forType(type))) {
                z[2] += n;
            }
        }

        // 3. Par jour (UTC) sur la periode.
        Map<LocalDate, Long> days = new TreeMap<>();
        TypedQuery<Object[]> dq = em.createQuery("SELECT a.type, a.detectedAt FROM StoredAnomaly a WHERE "
                + where(f, true), Object[].class);
        bind(dq, f, true);
        for (Object[] row : dq.getResultList()) {
            if (keep(f, (String) row[0])) {
                days.merge(LocalDate.ofInstant((Instant) row[1], ZoneOffset.UTC), 1L, Long::sum);
            }
        }

        // 4. Capteurs silencieux : anomalie SENSOR_SILENT ouverte (filtre de zone seulement).
        TypedQuery<Integer> sq = em.createQuery("SELECT DISTINCT a.sensorId FROM StoredAnomaly a WHERE a.status = :open"
                + " AND a.type = :silent AND a.sensorId IS NOT NULL"
                + (f.zoneId() != null ? " AND a.zoneId = :zoneId" : "") + " ORDER BY a.sensorId", Integer.class);
        sq.setParameter("open", AnomalyStatus.OPEN).setParameter("silent", SILENT);
        if (f.zoneId() != null) {
            sq.setParameter("zoneId", f.zoneId());
        }

        long total = byStatus.values().stream().mapToLong(Long::longValue).sum();
        List<ZoneCount> byZone = new ArrayList<>();
        zones.forEach((id, c) -> byZone.add(new ZoneCount(id, c[0], c[1], c[2])));
        List<DayCount> byDay = new ArrayList<>();
        days.forEach((d, n) -> byDay.add(new DayCount(d, n)));
        return new AnomalyDashboardStats(total, open, byStatus.get(AnomalyStatus.RESOLVED.name()), byType, bySeverity,
                byStatus, byZone, byDay, sq.getResultList());
    }

    private List<Object[]> grouped(String jpql, AnomalyStatsFilter f, boolean period) {
        TypedQuery<Object[]> q = em.createQuery(jpql, Object[].class);
        bind(q, f, period);
        if (jpql.contains(":open")) {
            q.setParameter("open", AnomalyStatus.OPEN);
        }
        return q.getResultList();
    }

    private static boolean keep(AnomalyStatsFilter f, String type) {
        return f.severity() == null || Severity.forType(type) == f.severity();
    }

    private static String where(AnomalyStatsFilter f, boolean period) {
        List<String> p = new ArrayList<>();
        p.add("1 = 1");
        if (f.zoneId() != null) {
            p.add("a.zoneId = :zoneId");
        }
        if (f.type() != null) {
            p.add("a.type = :type");
        }
        if (period && f.from() != null) {
            p.add("a.detectedAt >= :from");
        }
        if (period && f.to() != null) {
            p.add("a.detectedAt <= :to");
        }
        return String.join(" AND ", p);
    }

    private static void bind(TypedQuery<?> q, AnomalyStatsFilter f, boolean period) {
        if (f.zoneId() != null) {
            q.setParameter("zoneId", f.zoneId());
        }
        if (f.type() != null) {
            q.setParameter("type", f.type());
        }
        if (period && f.from() != null) {
            q.setParameter("from", f.from());
        }
        if (period && f.to() != null) {
            q.setParameter("to", f.to());
        }
    }

}
