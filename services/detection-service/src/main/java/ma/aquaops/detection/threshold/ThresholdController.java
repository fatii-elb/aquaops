package ma.aquaops.detection.threshold;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import ma.aquaops.detection.ruleadmin.ThresholdRuleBridge;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Seuils de detection par zone (FR-13). Lecture : les quatre roles. Modification : administrateur uniquement
 * (voir SecurityConfig). Le service de detection ne connait pas la liste des zones (elle est dans assets-service) :
 * toute zone d'identifiant positif est acceptee.
 */
@RestController
@RequestMapping("/api/detection/thresholds")
public class ThresholdController {

    /** Seuils d'une zone : {@code custom} est faux quand ce sont les valeurs par defaut. */
    public record ZoneThresholdView(int zoneId, boolean custom, ThresholdBody thresholds,
                                    Instant updatedAt, String updatedBy, boolean editable) {
    }

    public record ThresholdsView(ThresholdBody defaults, List<ZoneThresholdView> zones, boolean defaultsEditable) {
    }

    private final ThresholdService service;
    private final ThresholdRuleBridge bridge;

    public ThresholdController(ThresholdService service, ThresholdRuleBridge bridge) {
        this.service = service; this.bridge = bridge;
    }

    /** Seuils par defaut et zones personnalisees. Les zones absentes de la liste utilisent les valeurs par defaut. */
    @GetMapping
    public ThresholdsView list() {
        var defaults = bridge.project(null);
        List<ZoneThresholdView> zones = bridge.zoneIds().stream().map(id -> view(id, true)).toList();
        return new ThresholdsView(defaults.values(), zones, defaults.editable());
    }

    @GetMapping("/{zoneId}")
    public ResponseEntity<?> get(@PathVariable int zoneId) {
        if (zoneId < 1) {
            return invalidZone();
        }
        return ResponseEntity.ok(view(zoneId, bridge.zoneIds().contains(zoneId)));
    }

    @PutMapping("/{zoneId}")
    public ResponseEntity<?> put(@PathVariable int zoneId, @RequestBody(required = false) ThresholdBody body,
                                 Authentication authentication) {
        if (zoneId < 1) {
            return invalidZone();
        }
        List<FieldError> errors = ThresholdValidator.validate(body);
        if (!errors.isEmpty()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("errors", errors));
        }
        String user = authentication instanceof JwtAuthenticationToken jwt && jwt.getToken().getClaimAsString("preferred_username") != null
                ? jwt.getToken().getClaimAsString("preferred_username") : authentication != null ? authentication.getName() : null;
        bridge.save(zoneId, body, user);
        return ResponseEntity.ok(view(zoneId, true));
    }

    private static ResponseEntity<?> invalidZone() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("errors", List.of(new FieldError("zoneId", "L'identifiant de zone doit etre positif."))));
    }

    private ZoneThresholdView view(int zoneId, boolean custom) {
        ZoneThresholdEntity e = service.find(zoneId);
        var projection = bridge.project(zoneId);
        return new ZoneThresholdView(zoneId, custom, projection.values(), e == null ? null : e.updatedAt,
                e == null ? null : e.updatedBy, projection.editable());
    }
}
