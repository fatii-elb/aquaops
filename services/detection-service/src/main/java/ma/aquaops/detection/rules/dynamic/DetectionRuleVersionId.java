package ma.aquaops.detection.rules.dynamic;

import java.io.Serializable;
import java.util.Objects;

public class DetectionRuleVersionId implements Serializable {

    public String ruleId;
    public int version;

    public DetectionRuleVersionId() {
    }

    public DetectionRuleVersionId(String ruleId, int version) {
        this.ruleId = ruleId;
        this.version = version;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DetectionRuleVersionId that)) {
            return false;
        }
        return version == that.version && Objects.equals(ruleId, that.ruleId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(ruleId, version);
    }
}
