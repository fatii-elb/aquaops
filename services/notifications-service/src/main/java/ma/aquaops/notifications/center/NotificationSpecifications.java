package ma.aquaops.notifications.center;

import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

/** Traduit les filtres et la regle de visibilite en requete JPA (aucune concatenation SQL). */
final class NotificationSpecifications {

    private NotificationSpecifications() {
    }

    static Specification<NotificationEntity> visibleTo(Viewer viewer) {
        return (root, query, cb) -> {
            var manual = cb.equal(root.get("type"), "MANUAL_MESSAGE");
            var personal = viewer.userId() == null ? cb.disjunction()
                : cb.equal(root.get("recipientId"), viewer.userId());
            var mission = cb.equal(root.get("type"), "INTERVENTION_ASSIGNED");
            var usernameMatch = viewer.username() == null ? cb.disjunction() : cb.equal(root.get("assignedTo"), viewer.username());
            var missionRecipient = viewer.roles().contains("technicien")
                ? cb.or(cb.and(cb.isNotNull(root.get("recipientId")), personal), cb.and(cb.isNull(root.get("recipientId")), usernameMatch))
                : cb.disjunction();
            var automatic = viewer.seesEverything() ? cb.conjunction() : usernameMatch;
            return cb.or(cb.and(manual, personal), cb.and(mission, missionRecipient), cb.and(cb.not(manual), cb.not(mission), automatic));
        };
    }

    static Specification<NotificationEntity> matching(NotificationQuery f, Viewer viewer) {
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (f.q() != null && !f.q().isBlank()) {
                String like = "%" + escape(f.q().trim().toLowerCase(Locale.ROOT)) + "%";
                p.add(cb.or(
                    cb.like(cb.lower(root.get("title")), like, '\\'),
                    cb.like(cb.lower(root.get("message")), like, '\\')));
            }
            if (f.types() != null && !f.types().isEmpty()) {
                p.add(root.get("type").in(f.types()));
            }
            if (f.category() != null && !f.category().isBlank()) {
                p.add(cb.equal(root.get("category"), f.category()));
            }
            if (f.severities() != null && !f.severities().isEmpty()) {
                List<String> known = f.severities().stream().filter(s -> !"UNKNOWN".equals(s)).toList();
                List<Predicate> any = new ArrayList<>();
                if (!known.isEmpty()) {
                    any.add(root.get("severity").in(known));
                }
                if (f.severities().contains("UNKNOWN")) {
                    any.add(cb.isNull(root.get("severity")));
                }
                p.add(cb.or(any.toArray(Predicate[]::new)));
            }
            if (f.zoneId() != null) {
                p.add(cb.equal(root.get("zoneId"), f.zoneId()));
            }
            if (f.incidentId() != null) {
                p.add(cb.equal(root.get("incidentId"), f.incidentId()));
            }
            if (f.from() != null) {
                p.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), f.from()));
            }
            if (f.to() != null) {
                p.add(cb.lessThan(root.get("occurredAt"), f.to()));
            }
            if (f.read() != null) {
                Subquery<Long> sub = query.subquery(Long.class);
                var r = sub.from(NotificationReadEntity.class);
                sub.select(r.get("id")).where(
                    cb.equal(r.get("notificationId"), root.get("id")),
                    cb.equal(r.get("userId"), viewer.userId()));
                p.add(f.read() ? cb.exists(sub) : cb.not(cb.exists(sub)));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
