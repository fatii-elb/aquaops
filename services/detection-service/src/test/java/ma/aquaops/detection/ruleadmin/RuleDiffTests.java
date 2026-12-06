package ma.aquaops.detection.ruleadmin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RuleDiffTests {

    private static RuleSnapshot snap(String name, long persistence, double value) {
        RuleSettings s = new RuleSettings("AND", List.of(
                new RuleSettings.Condition("PRESSURE", "LT", value, "AVG", 30L)),
                60L, persistence, null, null, null, null, null);
        return new RuleSnapshot("X", name, null, RuleType.THRESHOLD, null, "HIGH", true, s);
    }

    @Test
    void ledifferencesNeListentQueLesChampsModifies() {
        List<FieldChange> d = RuleDiff.diff(snap("A", 10, 2.0), snap("A", 20, 2.0));
        assertEquals(1, d.size());
        assertEquals("settings.persistenceSeconds", d.get(0).field());
        assertEquals("10", d.get(0).before());
        assertEquals("20", d.get(0).after());
    }

    @Test
    void identiqueNeDonneAucuneDifference() {
        assertTrue(RuleDiff.diff(snap("A", 10, 2.0), snap("A", 10, 2.0)).isEmpty());
    }

    @Test
    void conditionAjouteeEstDetectee() {
        RuleSnapshot a = snap("A", 10, 2.0);
        RuleSettings st = a.settings();
        RuleSettings withTwo = new RuleSettings("AND", List.of(st.conditions().get(0),
                new RuleSettings.Condition("FLOW", "GT", 40.0, "LAST", 30L)),
                st.windowSeconds(), st.persistenceSeconds(), null, null, null, null, null);
        RuleSnapshot b = new RuleSnapshot("X", "A", null, RuleType.THRESHOLD, null, "HIGH", true, withTwo);
        List<FieldChange> d = RuleDiff.diff(a, b);
        assertTrue(d.stream().anyMatch(c -> c.field().equals("settings.conditions.count") && c.after().equals("2")));
        assertTrue(d.stream().anyMatch(c -> c.field().equals("settings.conditions[1].quantity")));
    }

    @Test
    void resumeTronque() {
        List<FieldChange> d = RuleDiff.diff(snap("A", 10, 2.0), snap("B", 99, 9.0));
        String s = RuleDiff.summarize(d, 40);
        assertTrue(s.length() <= 40, s);
        assertEquals("aucun changement de valeur", RuleDiff.summarize(List.of(), 40));
    }

    @Test
    void creationSansBaselineListeTout() {
        assertTrue(RuleDiff.diff(null, snap("A", 10, 2.0)).size() >= 6);
    }
}
