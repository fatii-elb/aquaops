package ma.aquaops.assets.web;

import jakarta.validation.Valid;
import java.util.List;
import ma.aquaops.assets.audit.AuditService;
import ma.aquaops.assets.model.Zone;
import ma.aquaops.assets.repository.ZoneRepository;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/assets/zones")
public class ZoneController {
    private final ZoneRepository repo;
    private final AuditService audit;

    public ZoneController(ZoneRepository repo, AuditService audit) { this.repo = repo; this.audit = audit; }

    @GetMapping
    public List<Zone> all() { return repo.findAll(); }

    @GetMapping("/{id}")
    public Zone one(@PathVariable Long id) {
        return repo.findById(id).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Zone introuvable"));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Zone create(@Valid @RequestBody Zone z) {
        z.id = null;
        Zone saved = repo.save(z);
        audit.record("CREATE", "ZONE", saved.id, "nom : " + saved.name);
        return saved;
    }

    @PutMapping("/{id}")
    @Transactional
    public Zone update(@PathVariable Long id, @Valid @RequestBody Zone z) {
        Zone previous = one(id);
        // Un PUT historique du formulaire Actifs ne doit pas effacer la géolocalisation.
        z.latitude = previous.latitude;
        z.longitude = previous.longitude;
        z.id = id;
        Zone saved = repo.save(z);
        audit.record("UPDATE", "ZONE", id, "nom : " + saved.name);
        return saved;
    }

    public record Location(Double latitude, Double longitude) {}

    @PutMapping("/{id}/location")
    @Transactional
    public Zone location(@PathVariable Long id, @RequestBody Location request,
            org.springframework.security.core.Authentication actor) {
        if (actor == null || actor.getAuthorities().stream().noneMatch(r -> r.getAuthority().equals("ROLE_administrateur")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrateur requis");
        if (request == null || (request.latitude() == null) != (request.longitude() == null)
            || (request.latitude() != null && (!Double.isFinite(request.latitude()) || !Double.isFinite(request.longitude())
                || Math.abs(request.latitude()) > 85.05112878 || Math.abs(request.longitude()) > 180)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Coordonnées invalides");
        Zone z = one(id);
        z.latitude = request.latitude(); z.longitude = request.longitude();
        Zone saved = repo.save(z);
        audit.record("ZONE_LOCATION_UPDATE", "ZONE", id, "Géolocalisation " + (z.latitude == null ? "retirée" : "modifiée"));
        return saved;
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable Long id) {
        Zone old = one(id);
        repo.deleteById(id);
        audit.record("DELETE", "ZONE", id, "nom : " + old.name);
    }
}
