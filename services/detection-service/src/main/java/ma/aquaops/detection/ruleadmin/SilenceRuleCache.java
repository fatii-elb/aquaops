package ma.aquaops.detection.ruleadmin;

import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class SilenceRuleCache {
    private static final Logger log = LoggerFactory.getLogger(SilenceRuleCache.class);
    public record Policy(boolean enabled, long seconds, String id, int version, String severity) {}
    private record Snapshot(Policy defaults, Map<Integer,Policy> zones) {}
    private volatile Snapshot snapshot = new Snapshot(null, Map.of());
    private final RuleAdminRuleRepository repository;
    private final JsonMapper json;
    public SilenceRuleCache(RuleAdminRuleRepository repository, JsonMapper json) { this.repository = repository; this.json = json; }
    public Policy forZone(Integer zone) {
        Snapshot current = snapshot;
        return zone == null ? current.defaults() : current.zones().getOrDefault(zone, current.defaults());
    }
    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(fixedDelayString = "${detection.rules.refresh-ms:10000}", initialDelayString = "${detection.rules.refresh-ms:10000}")
    public synchronized void refresh() {
        try {
            Policy defaults = null; Map<Integer,Policy> zones = new HashMap<>();
            for (DetectionRule r : repository.findAll()) {
                if (!RuleBootstrap.SILENCE.equals(r.code)) continue;
                RuleSettings settings = json.readValue(r.settingsJson, RuleSettings.class);
                if (settings.silenceSeconds() == null || settings.silenceSeconds() < 1) throw new IllegalStateException("Délai de silence invalide");
                Policy policy = new Policy(r.enabled, settings.silenceSeconds(), UUID.nameUUIDFromBytes(("aquaops-silence-rule:" + r.id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(), r.revision, r.severity);
                if (r.zoneId == null) defaults = policy; else zones.put(r.zoneId, policy);
            }
            snapshot = new Snapshot(defaults, Map.copyOf(zones));
        } catch (RuntimeException e) { log.warn("Règle de silence non rechargée, cache précédent conservé : {}", e.toString()); }
    }
}
