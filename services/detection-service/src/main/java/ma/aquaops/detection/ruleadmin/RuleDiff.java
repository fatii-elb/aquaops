package ma.aquaops.detection.ruleadmin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Calcule les differences entre deux instantanes, champ par champ (sans parcours JSON generique). */
public final class RuleDiff {

    private RuleDiff() {
    }

    public static List<FieldChange> diff(RuleSnapshot before, RuleSnapshot after) {
        Map<String, String> a = before == null ? Map.of() : flatten(before);
        Map<String, String> b = flatten(after);
        Set<String> keys = new LinkedHashSet<>(a.keySet());
        keys.addAll(b.keySet());
        List<FieldChange> changes = new ArrayList<>();
        for (String key : keys) {
            String x = a.getOrDefault(key, "");
            String y = b.getOrDefault(key, "");
            if (!Objects.equals(x, y)) {
                changes.add(new FieldChange(key, x, y));
            }
        }
        return changes;
    }

    static Map<String, String> flatten(RuleSnapshot s) {
        Map<String, String> m = new LinkedHashMap<>();
        put(m, "name", s.name());
        put(m, "description", s.description());
        put(m, "severity", s.severity());
        put(m, "enabled", s.enabled());
        RuleSettings st = s.settings();
        if (st == null) {
            return m;
        }
        put(m, "settings.operator", st.operator());
        put(m, "settings.windowSeconds", st.windowSeconds());
        put(m, "settings.persistenceSeconds", st.persistenceSeconds());
        put(m, "settings.cooldownSeconds", st.cooldownSeconds());
        put(m, "settings.hysteresisPercent", st.hysteresisPercent());
        put(m, "settings.minSensors", st.minSensors());
        put(m, "settings.silenceSeconds", st.silenceSeconds());
        put(m, "settings.assetState", st.assetState());
        List<RuleSettings.Condition> conditions = st.conditionsOrEmpty();
        put(m, "settings.conditions.count", conditions.size());
        for (int i = 0; i < conditions.size(); i++) {
            RuleSettings.Condition c = conditions.get(i);
            String p = "settings.conditions[" + i + "].";
            put(m, p + "quantity", c.quantity());
            put(m, p + "comparator", c.comparator());
            put(m, p + "value", c.value());
            put(m, p + "aggregate", c.aggregate());
            put(m, p + "windowSeconds", c.windowSeconds());
            put(m, p + "persistenceSeconds", c.persistenceSeconds());
            put(m, p + "minimumSamples", c.minimumSamples());
        }
        return m;
    }

    private static void put(Map<String, String> m, String key, Object value) {
        m.put(key, value == null ? "" : String.valueOf(value));
    }

    /** Resume lisible pour le journal d'audit : « champ : avant -> apres ; ... » (tronque). */
    public static String summarize(List<FieldChange> changes, int maxLength) {
        if (changes == null || changes.isEmpty()) {
            return "aucun changement de valeur";
        }
        StringBuilder sb = new StringBuilder();
        for (FieldChange c : changes) {
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(c.field()).append(" : ").append(c.before().isEmpty() ? "(vide)" : c.before())
                    .append(" -> ").append(c.after().isEmpty() ? "(vide)" : c.after());
            if (sb.length() > maxLength) {
                return sb.substring(0, Math.max(0, maxLength - 3)) + "...";
            }
        }
        return sb.toString();
    }
}
