package ma.aquaops.assets.kafka;

import java.time.Instant;
import ma.aquaops.assets.audit.AuditService;
import ma.aquaops.assets.repository.AuditLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Trace dans le journal d'audit les changements de regles de detection (FR-24) : qui, quand, quoi (avant/apres), motif.
 * Lit le topic rule-events (contrat contracts/events/rule-events.v1.json), produit par detection-service.
 * Memes regles que IncidentEventsAuditConsumer : message illisible, de version inconnue ou incomplet ignore sans
 * exception ; erreur d'ecriture en base remontee pour que Kafka rejoue le message ; rejeu sans doublon.
 */
@Component
public class RuleEventsAuditConsumer {
    private static final Logger log = LoggerFactory.getLogger(RuleEventsAuditConsumer.class);

    private final AuditService audit;
    private final AuditLogRepository repo;
    private final JsonMapper json;

    public RuleEventsAuditConsumer(AuditService audit, AuditLogRepository repo, JsonMapper json) {
        this.audit = audit;
        this.repo = repo;
        this.json = json;
    }

    @KafkaListener(topics = "rule-events", groupId = "assets-service-audit-rules",
                   autoStartup = "${assets.audit.kafka.enabled:true}")
    public void handle(String message) {
        JsonNode node;
        try {
            node = json.readTree(message);
        } catch (Exception e) {
            log.error("rule-events : message illisible, ignore ({})", e.getMessage());
            return;
        }
        if (node == null) {
            log.warn("rule-events : message vide, ignore");
            return;
        }
        String version = node.path("eventVersion").asString("");
        if (!"1".equals(version)) {
            log.warn("rule-events : eventVersion inconnue '{}', message ignore", version);
            return;
        }
        String eventType = node.path("eventType").asString("");
        String actor = node.path("actor").asString("");
        if (eventType.isBlank() || actor.isBlank()) {
            log.warn("rule-events : eventType ou actor manquant, message ignore");
            return;
        }
        Instant occurredAt;
        try {
            occurredAt = Instant.parse(node.path("occurredAt").asString(""));
        } catch (Exception e) {
            occurredAt = Instant.now();
        }
        long ruleId = node.path("ruleId").asLong(0L);
        // Un refus d'acces n'a pas de regle : on trace l'objet « RULE » sans identifiant.
        String entityId = ruleId == 0L ? null : String.valueOf(ruleId);
        String code = node.path("code").asString("");
        String detail = node.path("detail").asString("");
        String details = (code.isBlank() ? "" : code + " : ") + detail;

        if (repo.existsBySourceAndActionAndEntityIdAndOccurredAt(AuditService.SOURCE_RULES, eventType, entityId, occurredAt)) {
            return; // meme evenement rejoue par Kafka
        }
        audit.recordAs(occurredAt, actor, eventType, "RULE", entityId, details, AuditService.SOURCE_RULES);
    }
}
