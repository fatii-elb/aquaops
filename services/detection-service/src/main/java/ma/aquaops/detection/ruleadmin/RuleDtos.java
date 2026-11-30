package ma.aquaops.detection.ruleadmin;

import java.time.Instant;
import java.util.List;
import ma.aquaops.detection.threshold.FieldError;

/** Corps de requete et de reponse de l'API des regles. */
public final class RuleDtos {

    private RuleDtos() {
    }

    /** Modification complete d'une regle (PUT). {@code expectedVersion} : version vue par le client (verrou optimiste). */
    public record UpdateBody(String name, String description, String severity, RuleSettings settings,
                             Integer expectedVersion, String reason) {
    }

    /** Creation d'une surcharge de zone a partir d'un modele par defaut. Les champs absents sont repris du modele. */
    public record CreateOverrideBody(Long sourceRuleId, Integer zoneId, String name, String description,
                                     String severity, Boolean enabled, RuleSettings settings, String reason) {
    }

    public record EnabledBody(Boolean enabled, Integer expectedVersion, String reason) {
    }

    public record RestoreBody(Integer expectedVersion, String reason) {
    }

    /** Validation sans enregistrement. */
    public record ValidateBody(RuleType type, String name, String description, String severity, RuleSettings settings) {
    }

    public record ValidationResult(boolean valid, List<FieldError> errors) {
    }

    /** Une regle telle que la voit l'interface. {@code scope} : DEFAULT (modele) ou ZONE (surcharge). */
    public record RuleView(Long id, String code, String name, String description, RuleType type, String scope,
                           Integer zoneId, String severity, boolean enabled, int version, RuleSettings settings,
                           Instant createdAt, Instant updatedAt, String updatedBy) {
    }

    /** Regle effective d'une zone : {@code inherited} vrai quand c'est le modele par defaut qui s'applique. */
    public record EffectiveRuleView(boolean inherited, RuleView rule) {
    }

    public record RulePage(List<RuleView> content, int page, int size, long totalElements, int totalPages) {
    }

    /** Une version de l'historique. */
    public record VersionView(int version, String changeType, String author, String authorRole, String reason,
                              Integer restoredFrom, Instant createdAt, List<FieldChange> changes, RuleSnapshot snapshot) {
    }
}
