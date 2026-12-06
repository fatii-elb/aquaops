package ma.aquaops.assets.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.time.Instant;
import java.util.List;
import ma.aquaops.assets.kafka.RuleEventsAuditConsumer;
import ma.aquaops.assets.model.AuditLog;
import ma.aquaops.assets.repository.AuditLogRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/** Les evenements de regles (rule-events) arrivent dans le journal d'audit. handle(...) est appele directement. */
@SpringBootTest
@Transactional
class RuleEventsAuditConsumerTests {

    @Autowired RuleEventsAuditConsumer consumer;
    @Autowired AuditLogRepository repo;

    private static long newRuleId() { return 8_000_000_000L + (System.nanoTime() % 1_000_000_000L); }

    private List<AuditLog> rows(long ruleId) {
        return repo.findAll().stream()
            .filter(a -> "RULE".equals(a.entityType) && String.valueOf(ruleId).equals(a.entityId)).toList();
    }

    private static String event(String type, long id) {
        return "{\"eventVersion\":\"1\",\"eventType\":\"" + type + "\",\"ruleId\":" + id
            + ",\"code\":\"LEAK_PROBABLE\",\"zoneId\":3,\"version\":2,\"actor\":\"test-superviseur\","
            + "\"reason\":\"Reseau ancien\",\"detail\":\"version 2, zone 3 : settings.persistenceSeconds : 10 -> 25\","
            + "\"occurredAt\":\"2027-01-20T10:00:00Z\",\"champInconnu\":true}";
    }

    @Test
    void evenementValideCreeUneLigneQuiQuandQuoi() {
        long id = newRuleId();
        consumer.handle(event("RULE_UPDATED", id));
        List<AuditLog> r = rows(id);
        assertEquals(1, r.size());
        AuditLog a = r.get(0);
        assertEquals("test-superviseur", a.actor);
        assertEquals("RULE_UPDATED", a.action);
        assertEquals(Instant.parse("2027-01-20T10:00:00Z"), a.occurredAt);
        assertEquals("rule-events", a.source);
        assertEquals("LEAK_PROBABLE : version 2, zone 3 : settings.persistenceSeconds : 10 -> 25", a.details);
    }

    @Test
    void memeEvenementRejoueNeCreePasDeDoublon() {
        long id = newRuleId();
        consumer.handle(event("RULE_UPDATED", id));
        consumer.handle(event("RULE_UPDATED", id));
        assertEquals(1, rows(id).size());
    }

    @Test
    void refusDAccesSansRegleEstTrace() {
        long before = repo.count();
        consumer.handle("{\"eventVersion\":\"1\",\"eventType\":\"RULE_ACCESS_DENIED\",\"actor\":\"tech-x\","
            + "\"detail\":\"acces refuse : GET /api/detection/rules\",\"occurredAt\":\"2027-01-20T10:05:00Z\"}");
        assertEquals(before + 1, repo.count());
    }

    @Test
    void messagesInvalidesSontIgnoresSansException() {
        long before = repo.count();
        assertDoesNotThrow(() -> consumer.handle("pas du json"));
        assertDoesNotThrow(() -> consumer.handle("{\"eventVersion\":\"9\",\"eventType\":\"RULE_UPDATED\",\"actor\":\"x\"}"));
        assertDoesNotThrow(() -> consumer.handle("{\"eventVersion\":\"1\",\"actor\":\"x\"}"));
        assertDoesNotThrow(() -> consumer.handle("{\"eventVersion\":\"1\",\"eventType\":\"RULE_UPDATED\"}"));
        assertEquals(before, repo.count());
    }
}
