package ma.aquaops.detection.ruleadmin;

import java.time.Instant;
import java.util.List;

/**
 * Evenement d'audit d'une regle (contrat contracts/events/rule-events.v1.json). Publie sur Kafka apres la validation
 * de la transaction ; assets-service l'inscrit dans le journal d'audit. La trace durable et complete reste la table
 * detection_rule_version, ecrite dans la meme transaction que la modification.
 *
 * @param eventType RULE_CREATED, RULE_UPDATED, RULE_ENABLED, RULE_DISABLED, RULE_RESTORED ou RULE_ACCESS_DENIED
 */
public record RuleAuditEvent(
        String eventVersion,
        String eventType,
        Long ruleId,
        String code,
        Integer zoneId,
        Integer version,
        String actor,
        String actorRole,
        String reason,
        List<FieldChange> changes,
        String detail,
        Instant occurredAt) {

    public static final String VERSION = "1";
}
