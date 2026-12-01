package ma.aquaops.detection.ruleadmin;

import java.util.List;
import ma.aquaops.detection.ruleadmin.RuleAdminService.Actor;
import ma.aquaops.detection.ruleadmin.RuleDtos.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * API de gestion des regles de detection. Droits (voir SecurityConfig) : lecture pour operateur, superviseur et
 * administrateur ; ecriture pour superviseur et administrateur ; le technicien n'a aucun acces. Les modeles par
 * defaut ne sont modifiables que par l'administrateur (controle dans le service).
 */
@RestController
@RequestMapping("/api/detection")
public class RuleAdminController {

    /** Du plus puissant au moins puissant : on garde le premier role present. */
    private static final List<String> ROLES = List.of("administrateur", "superviseur", "operateur", "technicien");

    private final RuleAdminService service;

    public RuleAdminController(RuleAdminService service) {
        this.service = service;
    }

    @GetMapping("/rules")
    public RulePage list(@RequestParam(name = "zoneId", required = false) Integer zoneId,
                         @RequestParam(name = "scope", required = false) String scope,
                         @RequestParam(name = "type", required = false) RuleType type,
                         @RequestParam(name = "severity", required = false) String severity,
                         @RequestParam(name = "enabled", required = false) Boolean enabled,
                         @RequestParam(name = "q", required = false) String q,
                         @RequestParam(name = "page", defaultValue = "0") int page,
                         @RequestParam(name = "size", defaultValue = "20") int size) {
        return service.search(zoneId, scope, type, severity, enabled, q, page, size);
    }

    @GetMapping("/rules/{id}")
    public RuleView get(@PathVariable long id) {
        return service.get(id);
    }

    @GetMapping("/zones/{zoneId}/rules/effective")
    public ResponseEntity<?> effective(@PathVariable int zoneId) {
        if (zoneId < 1) {
            return ResponseEntity.badRequest().body(java.util.Map.of("errors",
                    List.of(new ma.aquaops.detection.threshold.FieldError("zoneId", "L'identifiant de zone doit etre positif."))));
        }
        return ResponseEntity.ok(service.effective(zoneId));
    }

    @PostMapping("/rules")
    public ResponseEntity<RuleView> createOverride(@RequestBody CreateOverrideBody body, Authentication auth) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createOverride(body, actor(auth)));
    }

    @PutMapping("/rules/{id}")
    public RuleView update(@PathVariable long id, @RequestBody UpdateBody body, Authentication auth) {
        return service.update(id, body, actor(auth));
    }

    @PatchMapping("/rules/{id}/enabled")
    public RuleView setEnabled(@PathVariable long id, @RequestBody EnabledBody body, Authentication auth) {
        return service.setEnabled(id, body, actor(auth));
    }

    @PostMapping("/rules/validate")
    public ValidationResult validate(@RequestBody ValidateBody body) {
        return service.validate(body);
    }

    @GetMapping("/rules/{id}/history")
    public List<VersionView> history(@PathVariable long id) {
        return service.history(id);
    }

    @PostMapping("/rules/{id}/restore/{version}")
    public RuleView restore(@PathVariable long id, @PathVariable int version, @RequestBody RestoreBody body,
                            Authentication auth) {
        return service.restore(id, version, body, actor(auth));
    }

    static Actor actor(Authentication auth) {
        if (auth == null) {
            return new Actor("system", null, false);
        }
        List<String> mine = auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        String role = ROLES.stream().filter(r -> mine.contains("ROLE_" + r)).findFirst().orElse(null);
        return new Actor(username(auth), role, mine.contains("ROLE_administrateur"));
    }

    static String username(Authentication auth) {
        if (auth instanceof JwtAuthenticationToken token) {
            String name = token.getToken().getClaimAsString("preferred_username");
            if (name != null && !name.isBlank()) {
                return name;
            }
        }
        String name = auth.getName();
        return name == null || name.isBlank() ? "system" : name;
    }
}
