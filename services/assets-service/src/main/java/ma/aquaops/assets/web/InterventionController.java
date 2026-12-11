package ma.aquaops.assets.web;

import jakarta.persistence.criteria.Predicate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import ma.aquaops.assets.audit.AuditService;
import ma.aquaops.assets.model.Intervention;
import ma.aquaops.assets.model.InterventionStatus;
import ma.aquaops.assets.repository.InterventionRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/assets/interventions")
public class InterventionController {
    private final InterventionRepository repo;
    private final AuditService audit;
    private final ma.aquaops.assets.kafka.MissionNoticeQueue notices;

    public InterventionController(InterventionRepository repo, AuditService audit, ma.aquaops.assets.kafka.MissionNoticeQueue notices) {
        this.repo = repo; this.audit = audit; this.notices = notices;
    }

    /** Corps de la requete d'affectation : equipe obligatoire, technicien facultatif. */
    public record AssignRequest(@NotBlank String team, String assignedTo) {}

    /** Corps de la requete de changement de statut. */
    public record StatusRequest(@NotNull InterventionStatus status) {}

    @GetMapping
    public List<Intervention> all(@RequestParam(name = "incidentId", required = false) Long incidentId, Authentication auth) {
        List<Intervention> items = incidentId == null ? repo.findAll() : repo.findByIncidentId(incidentId);
        if (technicianOnly(auth)) {
            String name = username(auth);
            return items.stream().filter(i -> name != null && name.equals(i.assignedTo)).toList();
        }
        return items;
    }

    /** Une page de resultats de la recherche d'interventions. */
    public record InterventionPage(List<Intervention> content, int page, int size,
                                   long totalElements, int totalPages) {}

    /**
     * Page « Interventions » : liste paginee, filtrable et triee (plus recentes d'abord).
     * Visibilite : superviseur et administrateur voient tout ; un technicien ne voit que ses
     * propres interventions (le filtre assignedTo est impose par le serveur) ; tout autre
     * utilisateur recoit 403. La liste par incident applique egalement le filtrage des techniciens.
     */
    @GetMapping("/search")
    public InterventionPage search(
            @RequestParam(name = "id", required = false) Long id,
            @RequestParam(name = "status", required = false) InterventionStatus status,
            @RequestParam(name = "team", required = false) String team,
            @RequestParam(name = "assignedTo", required = false) String assignedTo,
            @RequestParam(name = "incidentId", required = false) Long incidentId,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "from", required = false) Instant from,
            @RequestParam(name = "to", required = false) Instant to,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            Authentication auth) {
        String forcedTechnician = null;
        if (!hasAnyRole(auth, "ROLE_superviseur", "ROLE_administrateur")) {
            if (!hasAnyRole(auth, "ROLE_technicien"))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Acces reserve aux techniciens, superviseurs et administrateurs");
            forcedTechnician = username(auth);
            if (forcedTechnician == null)
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Technicien non identifie");
        }
        if (from != null && to != null && from.isAfter(to))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La date de debut doit preceder la date de fin");

        // Copie finale : forcedTechnician est reaffecte plus haut et ne peut pas etre capture par la lambda.
        final String forced = forcedTechnician;
        String technicianFilter = forced != null ? forced : blankToNull(assignedTo);
        String teamFilter = blankToNull(team);
        String text = blankToNull(q);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));

        Specification<Intervention> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (id != null) p.add(cb.equal(root.get("id"), id));
            if (status != null) p.add(cb.equal(root.get("status"), status));
            if (incidentId != null) p.add(cb.equal(root.get("incidentId"), incidentId));
            if (teamFilter != null)
                p.add(cb.like(cb.lower(root.get("team")), "%" + teamFilter.toLowerCase() + "%"));
            if (technicianFilter != null) {
                // Un technicien : egalite exacte (jamais de recherche partielle sur ses droits).
                if (forced != null) p.add(cb.equal(root.get("assignedTo"), technicianFilter));
                else p.add(cb.like(cb.lower(root.get("assignedTo")), "%" + technicianFilter.toLowerCase() + "%"));
            }
            if (from != null) p.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            if (to != null) p.add(cb.lessThanOrEqualTo(root.get("createdAt"), to));
            if (text != null) {
                String like = "%" + text.toLowerCase() + "%";
                List<Predicate> any = new ArrayList<>();
                any.add(cb.like(cb.lower(root.get("team")), like));
                any.add(cb.like(cb.lower(root.get("assignedTo")), like));
                if (text.chars().allMatch(Character::isDigit) && text.length() <= 18) {
                    long n = Long.parseLong(text);
                    any.add(cb.equal(root.get("incidentId"), n));
                    any.add(cb.equal(root.get("id"), n));
                }
                p.add(cb.or(any.toArray(new Predicate[0])));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        var result = repo.findAll(spec, PageRequest.of(safePage, safeSize,
            Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"))));
        return new InterventionPage(result.getContent(), result.getNumber(), result.getSize(),
            result.getTotalElements(), result.getTotalPages());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static boolean hasAnyRole(Authentication auth, String... roles) {
        if (auth == null) return false;
        List<String> wanted = List.of(roles);
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(wanted::contains);
    }

    private static boolean technicianOnly(Authentication auth) {
        return hasAnyRole(auth, "ROLE_technicien") && !hasAnyRole(auth, "ROLE_superviseur", "ROLE_administrateur");
    }

    private static String username(Authentication auth) {
        return auth instanceof JwtAuthenticationToken t ? t.getToken().getClaimAsString("preferred_username") : null;
    }

    @GetMapping("/{id}")
    public Intervention one(@PathVariable Long id, Authentication auth) {
        Intervention item = repo.findById(id).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Intervention introuvable"));
        if (technicianOnly(auth) && (username(auth) == null || !username(auth).equals(item.assignedTo))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Intervention introuvable");
        }
        return item;
    }

    /** Cree une intervention Planifiee, liee a un incident, sans equipe ni technicien. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Intervention create(@Valid @RequestBody Intervention x) {
        x.id = null;
        x.team = null;
        x.assignedTo = null;
        x.status = InterventionStatus.PLANNED;
        x.createdAt = Instant.now();
        Intervention saved = repo.save(x);
        audit.record("CREATE", "INTERVENTION", saved.id, "incident " + saved.incidentId);
        return saved;
    }

    /** Affecte (ou reaffecte) l'intervention a une equipe et, si fourni, a un technicien. */
    @PutMapping("/{id}/assign")
    @Transactional
    public Intervention assign(@PathVariable Long id, @Valid @RequestBody AssignRequest r) {
        Intervention i = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Intervention introuvable"));
        if (i.status == InterventionStatus.DONE)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Intervention deja terminee");
        String previousAssignee = i.assignedTo;
        i.team = r.team().trim();
        i.assignedTo = (r.assignedTo() == null || r.assignedTo().isBlank()) ? null : r.assignedTo().trim();
        Intervention saved = repo.save(i);
        audit.record("ASSIGN", "INTERVENTION", id,
            "equipe " + saved.team + (saved.assignedTo == null ? "" : ", technicien " + saved.assignedTo));
        if (saved.assignedTo != null && !java.util.Objects.equals(previousAssignee, saved.assignedTo)) {
            Authentication actor = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            notices.enqueue(saved, username(actor), null);
        }
        return saved;
    }

    /**
     * Change le statut (SCRUM-42). Seul le technicien assigne, un superviseur ou un
     * administrateur peut le faire (sinon 403). Transition invalide : 409.
     */
    @PutMapping("/{id}/status")
    @Transactional
    public Intervention changeStatus(@PathVariable Long id, @Valid @RequestBody StatusRequest r,
                                     Authentication auth) {
        Intervention i = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Intervention introuvable"));
        if (!canChangeStatus(auth, i))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Seul le technicien assigne ou un superviseur peut changer le statut");
        if (!i.status.canMoveTo(r.status()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Transition interdite : " + i.status + " -> " + r.status());
        InterventionStatus before = i.status;
        i.status = r.status();
        Intervention saved = repo.save(i);
        audit.record("STATUS_CHANGE", "INTERVENTION", id, before + " -> " + saved.status);
        return saved;
    }

    private boolean canChangeStatus(Authentication auth, Intervention i) {
        if (auth == null) return false;
        boolean superviseur = auth.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .anyMatch(a -> a.equals("ROLE_superviseur") || a.equals("ROLE_administrateur"));
        if (superviseur) return true;
        if (i.assignedTo == null || !(auth instanceof JwtAuthenticationToken token)) return false;
        return i.assignedTo.equals(token.getToken().getClaimAsString("preferred_username"));
    }
}
