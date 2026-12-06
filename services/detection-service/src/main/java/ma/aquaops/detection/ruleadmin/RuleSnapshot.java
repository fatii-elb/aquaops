package ma.aquaops.detection.ruleadmin;

/** Instantane complet d'une regle : ce qui est stocke dans chaque version immuable. */
public record RuleSnapshot(
        String code,
        String name,
        String description,
        RuleType type,
        Integer zoneId,
        String severity,
        boolean enabled,
        RuleSettings settings) {
}
