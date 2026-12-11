package ma.aquaops.notifications.center;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Coeur du centre de notifications : enregistrement deduplique, lecture filtree et etat de lecture par utilisateur.
 * Toute lecture passe par la regle de visibilite du {@link Viewer}.
 */
@Service
public class NotificationCenterService {

    private static final Logger log = LoggerFactory.getLogger(NotificationCenterService.class);
    public static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> SORTABLE = Set.of("occurredAt", "severity");

    private final NotificationRepository notifications;
    private final NotificationReadRepository reads;
    private final NotificationStreamHub hub;
    private final Clock clock;
    private final Duration dedupWindow;

    public NotificationCenterService(NotificationRepository notifications, NotificationReadRepository reads,
            NotificationStreamHub hub, Clock clock,
            @Value("${aquaops.notifications.dedup-window:PT10M}") Duration dedupWindow) {
        this.notifications = notifications;
        this.reads = reads;
        this.hub = hub;
        this.clock = clock;
        this.dedupWindow = dedupWindow;
    }

    /* ---------------- ecriture ---------------- */

    /**
     * Enregistre la notification si elle n'existe pas deja (cle unique, puis fenetre pour une anomalie persistante),
     * puis la pousse aux clients connectes. Renvoie vide pour un doublon.
     */
    public Optional<NotificationEntity> ingest(NotificationEntity candidate) {
        if (notifications.existsByDedupKey(candidate.dedupKey)) {
            log.debug("Notification en double ignoree : {}", candidate.dedupKey);
            return Optional.empty();
        }
        if (candidate.dedupGroup != null
                && notifications.existsByDedupGroupAndOccurredAtAfter(candidate.dedupGroup, candidate.occurredAt.minus(dedupWindow))) {
            log.debug("Notification dans la fenetre de deduplication ignoree : {}", candidate.dedupGroup);
            return Optional.empty();
        }
        if (candidate.assignedTo == null && candidate.incidentId != null && !"OPEN".equals(candidate.incidentStatus)) {
            // Les evenements qui suivent l'affectation ne repetent pas toujours le technicien : on le reprend.
            notifications.findFirstByIncidentIdAndAssignedToIsNotNullOrderByIdDesc(candidate.incidentId)
                .ifPresent(previous -> candidate.assignedTo = previous.assignedTo);
        }
        NotificationEntity saved;
        try {
            saved = notifications.saveAndFlush(candidate);
        } catch (DataIntegrityViolationException e) {
            // Deux consommateurs ont recu le meme evenement en meme temps : l'index unique tranche.
            log.debug("Notification deja enregistree par un autre consommateur : {}", candidate.dedupKey);
            return Optional.empty();
        }
        hub.publish(saved);
        return Optional.of(saved);
    }

    /** Ecriture atomique du lot, publication uniquement apres commit. */
    @Transactional
    public int sendManual(Viewer sender, List<CommunicationController.Contact> targets,
            CommunicationController.Message request, Integer zoneId) {
        Instant now = clock.instant();
        List<NotificationEntity> rows = targets.stream().map(target -> {
            NotificationEntity n = new NotificationEntity();
            n.type = "MANUAL_MESSAGE";
            n.category = "MESSAGE";
            n.title = request.title().trim();
            n.message = request.message().trim();
            n.severity = request.severity();
            n.severityRank = NotificationFactory.severityRank(n.severity);
            n.source = "manual";
            n.actor = sender.username();
            n.senderId = sender.userId();
            n.recipientId = target.id();
            n.recipientName = target.username();
            n.incidentId = request.incidentId();
            n.zoneId = zoneId;
            n.occurredAt = now;
            n.createdAt = now;
            n.dedupKey = "manual:" + java.util.UUID.randomUUID();
            return n;
        }).toList();
        List<NotificationEntity> saved = notifications.saveAllAndFlush(rows);
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
            new org.springframework.transaction.support.TransactionSynchronization() {
                @Override public void afterCommit() { saved.forEach(hub::publish); }
            });
        return saved.size();
    }

    @Transactional(readOnly = true)
    public CommunicationController.SentPage sent(Viewer sender, Integer incidentId, int page) {
        Specification<NotificationEntity> own = (root, query, cb) -> cb.and(
            cb.equal(root.get("type"), "MANUAL_MESSAGE"), cb.equal(root.get("senderId"), sender.userId()),
            incidentId == null ? cb.conjunction() : cb.equal(root.get("incidentId"), incidentId));
        var rows = notifications.findAll(own, PageRequest.of(page, 20, Sort.by(Sort.Direction.DESC, "id")));
        return new CommunicationController.SentPage(rows.getContent().stream().map(n ->
            new CommunicationController.Sent(n.id, n.recipientName, n.title, n.message, n.incidentId, n.occurredAt)).toList(), rows.hasNext());
    }

    /* ---------------- lecture ---------------- */

    @Transactional(readOnly = true)
    public NotificationPage list(Viewer viewer, NotificationQuery query, int page, int size, String sort) {
        int safeSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        PageRequest request = PageRequest.of(Math.max(0, page), safeSize, toSort(sort));
        Page<NotificationEntity> result = notifications.findAll(spec(viewer, query), request);
        Map<Long, Instant> readAt = readAtFor(viewer, result.getContent());
        List<NotificationDto> content = result.getContent().stream()
            .map(n -> NotificationDto.of(n, readAt.get(n.id), false))
            .toList();
        return new NotificationPage(content, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public Optional<NotificationDto> detail(Viewer viewer, long id) {
        return visible(viewer, id).map(n -> NotificationDto.of(n, readAt(viewer, n.id), true));
    }

    @Transactional(readOnly = true)
    public NotificationSummary summary(Viewer viewer) {
        NotificationQuery none = NotificationQuery.none();
        long total = notifications.count(spec(viewer, none));
        long unread = notifications.count(spec(viewer, withRead(none, false)));
        NotificationQuery critical = new NotificationQuery(null, List.of(), null, List.of("CRITICAL"), null, null, null, null, null);
        long criticalTotal = notifications.count(spec(viewer, critical));
        long criticalUnread = notifications.count(spec(viewer, withRead(critical, false)));
        NotificationQuery recent = new NotificationQuery(null, List.of(), null, List.of(), null, null, null,
            clock.instant().minus(Duration.ofHours(24)), null);
        long last24h = notifications.count(spec(viewer, recent));
        return new NotificationSummary(total, unread, total - unread, criticalTotal, criticalUnread, last24h);
    }

    /** Notifications posterieures a lastEventId, visibles par l'utilisateur (reprise du flux temps reel). */
    @Transactional(readOnly = true)
    public List<NotificationDto> since(Viewer viewer, long lastEventId, int max) {
        Specification<NotificationEntity> after = (root, q, cb) -> cb.greaterThan(root.get("id"), lastEventId);
        Page<NotificationEntity> page = notifications.findAll(NotificationSpecifications.visibleTo(viewer).and(after),
            PageRequest.of(0, max, Sort.by(Sort.Direction.ASC, "id")));
        Map<Long, Instant> readAt = readAtFor(viewer, page.getContent());
        return page.getContent().stream().map(n -> NotificationDto.of(n, readAt.get(n.id), false)).toList();
    }

    /* ---------------- etat de lecture ---------------- */

    /**
     * Marque lue (true) ou non lue (false). Vide si la notification n'existe pas ou n'est pas visible.
     * Idempotent, y compris sous concurrence (T-12) : deux « marquer lu » simultanes (double clic, cloche et page
     * ouvertes ensemble) se heurtaient a l'index unique (notification, utilisateur) et le second repondait 500.
     * L'insertion se fait dans sa propre transaction ; un doublon signifie « deja lue » et n'est pas une erreur.
     */
    public Optional<NotificationDto> setRead(Viewer viewer, long id, boolean read) {
        Optional<NotificationEntity> found = visible(viewer, id);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        NotificationEntity n = found.get();
        if (read) {
            if (reads.findByNotificationIdAndUserId(n.id, viewer.userId()).isEmpty()) {
                try {
                    reads.saveAndFlush(new NotificationReadEntity(n.id, viewer.userId(), clock.instant()));
                } catch (DataIntegrityViolationException e) {
                    log.debug("Notification {} deja marquee lue par une requete concurrente", n.id);
                }
            }
        } else {
            reads.deleteByNotificationIdAndUserId(n.id, viewer.userId());
        }
        return Optional.of(NotificationDto.of(n, readAt(viewer, n.id), false));
    }

    /**
     * « Tout marquer comme lu » : seulement ce que l'utilisateur voit, eventuellement restreint par des filtres.
     * Chaque lot est enregistre dans sa propre transaction : si une autre requete marque lue une notification du lot
     * en meme temps, le lot est relu au tour suivant (sans elle) au lieu de faire echouer toute l'action (T-12).
     */
    public int markAllRead(Viewer viewer, NotificationQuery query) {
        Instant now = clock.instant();
        int updated = 0;
        int rounds = 0;
        // L'ensemble « non lues » diminue a chaque lot : on relit toujours la premiere page.
        Specification<NotificationEntity> unread = spec(viewer, withRead(query, false));
        while (rounds < 1000) {
            rounds++;
            List<NotificationEntity> batch = notifications.findAll(unread, PageRequest.of(0, 500, Sort.by("id"))).getContent();
            if (batch.isEmpty()) {
                break;
            }
            try {
                reads.saveAllAndFlush(batch.stream().map(n -> new NotificationReadEntity(n.id, viewer.userId(), now)).toList());
                updated += batch.size();
            } catch (DataIntegrityViolationException e) {
                log.debug("Lot de « tout marquer comme lu » en concurrence avec une autre requete : relu");
            }
        }
        return updated;
    }

    /* ---------------- outils ---------------- */

    private Optional<NotificationEntity> visible(Viewer viewer, long id) {
        return notifications.findById(id).filter(viewer::canSee);
    }

    private Instant readAt(Viewer viewer, Long notificationId) {
        return reads.findByNotificationIdAndUserId(notificationId, viewer.userId()).map(r -> r.readAt).orElse(null);
    }

    private Map<Long, Instant> readAtFor(Viewer viewer, List<NotificationEntity> list) {
        if (list.isEmpty()) {
            return Map.of();
        }
        return reads.findByUserIdAndNotificationIdIn(viewer.userId(), list.stream().map(n -> n.id).toList()).stream()
            .collect(Collectors.toMap(r -> r.notificationId, r -> r.readAt, (a, b) -> a));
    }

    private static Specification<NotificationEntity> spec(Viewer viewer, NotificationQuery query) {
        return NotificationSpecifications.visibleTo(viewer).and(NotificationSpecifications.matching(query, viewer));
    }

    private static NotificationQuery withRead(NotificationQuery q, boolean read) {
        return new NotificationQuery(q.q(), q.types(), q.category(), q.severities(), read, q.zoneId(), q.incidentId(), q.from(), q.to());
    }

    /** sort = « champ,direction » ; champs autorises : occurredAt, severity. Par defaut : plus recentes d'abord. */
    static Sort toSort(String sort) {
        String field = "occurredAt";
        Sort.Direction direction = Sort.Direction.DESC;
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            if (SORTABLE.contains(parts[0].trim())) {
                field = parts[0].trim();
            }
            if (parts.length > 1 && "asc".equalsIgnoreCase(parts[1].trim())) {
                direction = Sort.Direction.ASC;
            }
        }
        Function<String, String> column = f -> "severity".equals(f) ? "severityRank" : f;
        return Sort.by(direction, column.apply(field)).and(Sort.by(direction, "id"));
    }
}
