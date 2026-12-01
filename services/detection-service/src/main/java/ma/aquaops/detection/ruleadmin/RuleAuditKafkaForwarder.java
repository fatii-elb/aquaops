package ma.aquaops.detection.ruleadmin;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * Transmet les evenements d'audit des regles a Kafka, uniquement apres la validation de la transaction
 * (une modification annulee ne laisse aucune trace dans le journal central). L'envoi se fait dans un fil
 * separe : un Kafka indisponible ne ralentit ni ne fait echouer la requete ; l'echec est journalise et
 * l'historique reste disponible dans detection_rule_version.
 */
@Component
@ConditionalOnProperty(name = "detection.rules.audit.enabled", havingValue = "true", matchIfMissing = true)
public class RuleAuditKafkaForwarder {

    private static final Logger log = LoggerFactory.getLogger(RuleAuditKafkaForwarder.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final JsonMapper json;
    private final String topic;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread t = new Thread(runnable, "rule-audit-forwarder");
        t.setDaemon(true);
        return t;
    });

    public RuleAuditKafkaForwarder(KafkaTemplate<String, String> kafkaTemplate, JsonMapper json,
                                   @Value("${detection.rules.audit.topic:rule-events}") String topic) {
        this.kafkaTemplate = kafkaTemplate;
        this.json = json;
        this.topic = topic;
    }

    /** fallbackExecution : un refus d'acces (403) n'a pas de transaction mais doit quand meme etre trace. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(RuleAuditEvent event) {
        executor.execute(() -> {
            try {
                String key = event.code() == null ? "rules" : event.code();
                kafkaTemplate.send(topic, key, json.writeValueAsString(event));
            } catch (RuntimeException e) {
                log.error("Evenement d'audit {} non publie ({}) : {}", event.eventType(), event.code(), e.toString());
            }
        });
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
