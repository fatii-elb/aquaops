package ma.aquaops.detection.ruleadmin;

import java.util.*;
import ma.aquaops.detection.ruleadmin.RuleDtos.*;
import ma.aquaops.detection.threshold.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Compatibility view for FR-13. The versioned rules are authoritative when the four models exist. */
@Service
public class ThresholdRuleBridge {
    private static final Set<String> CODES = Set.of(RuleBootstrap.LEAK, RuleBootstrap.LOW_LEVEL, RuleBootstrap.SILENCE);
    private final RuleAdminService rules;
    private final ThresholdService legacy;
    public ThresholdRuleBridge(RuleAdminService rules, ThresholdService legacy) {
        this.rules = rules; this.legacy = legacy;
    }

    public record Projection(ThresholdBody values, boolean editable) {}
    private List<RuleView> defaults() {
        return rules.search(null, "DEFAULT", null, null, null, null, 0, 100).content();
    }
    private List<RuleView> effective(int zone) {
        return rules.effective(zone).stream().map(EffectiveRuleView::rule).toList();
    }
    public List<Integer> zoneIds() {
        Set<Integer> ids = new TreeSet<>();
        legacy.customZones().forEach(z -> ids.add(z.zoneId));
        for (int page = 0; ; page++) {
            RulePage result = rules.search(null, "ZONE", null, null, null, null, page, 100);
            result.content().stream().filter(r -> CODES.contains(r.code())).forEach(r -> ids.add(r.zoneId()));
            if ((long)(page + 1) * 100 >= result.totalElements() || result.content().isEmpty()) break;
        }
        return List.copyOf(ids);
    }
    public Projection project(Integer zone) {
        ZoneThresholdEntity own = zone == null ? null : legacy.find(zone);
        ThresholdBody fallback = ThresholdBody.of(own == null ? legacy.defaults() : own.toThresholds());
        return projection(zone == null ? defaults() : effective(zone), fallback);
    }
    static Projection projection(List<RuleView> views, ThresholdBody fallback) {
        if (views.isEmpty()) return new Projection(fallback, true); // seed intentionally disabled
        RuleView leak = find(views, RuleBootstrap.LEAK), level = find(views, RuleBootstrap.LOW_LEVEL), silence = find(views, RuleBootstrap.SILENCE);
        if (leak == null || level == null || silence == null || !standard(leak, level, silence))
            return new Projection(fallback, false);
        RuleSettings.Condition pressure = condition(leak.settings(), "PRESSURE", "LT");
        RuleSettings.Condition flow = condition(leak.settings(), "FLOW", "GT");
        RuleSettings.Condition water = condition(level.settings(), "LEVEL", "LT");
        return new Projection(new ThresholdBody(pressure.value(), flow.value(), pressure.persistenceSeconds(),
                silence.settings().silenceSeconds(), water.value()), true);
    }
    private static RuleView find(List<RuleView> views, String code) {
        return views.stream().filter(r -> code.equals(r.code())).findFirst().orElse(null);
    }
    private static RuleSettings.Condition condition(RuleSettings s, String metric, String comparator) {
        return s.conditionsOrEmpty().stream().filter(c -> metric.equals(c.quantity()) && comparator.equals(c.comparator())
                && "LAST".equals(c.aggregate()) && c.value() != null).findFirst().orElse(null);
    }
    private static boolean standard(RuleView leak, RuleView level, RuleView silence) {
        RuleSettings l = leak.settings(), w = level.settings(), s = silence.settings();
        RuleSettings.Condition p = condition(l, "PRESSURE", "LT");
        return "AND".equals(l.operator()) && l.conditionsOrEmpty().size() == 2 && p != null
                && p.persistenceSeconds() != null && p.persistenceSeconds() > 0
                && condition(l, "FLOW", "GT") != null && w.conditionsOrEmpty().size() == 1
                && condition(w, "LEVEL", "LT") != null && s.silenceSeconds() != null;
    }
    private static RuleSettings.Condition change(RuleSettings.Condition c, Double value, Long duration) {
        return new RuleSettings.Condition(c.quantity(), c.comparator(), value, c.aggregate(), c.windowSeconds(), duration, c.minimumSamples());
    }
    static RuleSettings replace(String code, RuleSettings s, ThresholdBody b) {
        List<RuleSettings.Condition> conditions = s.conditions();
        Long silence = s.silenceSeconds();
        if (RuleBootstrap.LEAK.equals(code)) conditions = s.conditionsOrEmpty().stream().map(c ->
                "PRESSURE".equals(c.quantity()) ? change(c, b.leakMinPressure(), b.leakDurationSeconds()) : change(c, b.leakMaxFlow(), c.persistenceSeconds())).toList();
        else if (RuleBootstrap.LOW_LEVEL.equals(code)) conditions = s.conditionsOrEmpty().stream().map(c -> change(c, b.tankMinLevel(), c.persistenceSeconds())).toList();
        else if (RuleBootstrap.SILENCE.equals(code)) silence = b.silenceThresholdSeconds();
        return new RuleSettings(s.operator(), conditions, s.windowSeconds(), s.persistenceSeconds(), s.cooldownSeconds(), s.hysteresisPercent(), s.minSensors(), silence, s.assetState());
    }
    @Transactional
    public ZoneThresholdEntity save(int zone, ThresholdBody b, String user) {
        List<RuleView> views = effective(zone);
        if (!views.isEmpty()) {
            if (!projection(views, b).editable()) throw new RuleExceptions.Invalid(List.of(new FieldError("body", "Configuration avancée : utilisez les règles effectives pour cette zone.")));
            var actor = new RuleAdminService.Actor(user == null || user.isBlank() ? "administrateur" : user, "administrateur", true);
            String reason = "Modification depuis Seuils par zone";
            for (RuleView r : views) {
                if (!CODES.contains(r.code())) continue;
                RuleSettings wanted = replace(r.code(), r.settings(), b);
                if (r.zoneId() == null) {
                    // A complete legacy threshold submission is a zone-specific snapshot, including unchanged values.
                    rules.createOverride(new CreateOverrideBody(r.id(), zone, null, null, null, null, wanted, reason), actor);
                } else if (!wanted.equals(r.settings())) {
                    rules.update(r.id(), new UpdateBody(r.name(), r.description(), r.severity(), wanted, r.version(), reason), actor);
                }
            }
        }
        return legacy.save(zone, b, user);
    }
}
