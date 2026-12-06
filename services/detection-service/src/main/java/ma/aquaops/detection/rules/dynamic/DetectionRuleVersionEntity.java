package ma.aquaops.detection.rules.dynamic;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@IdClass(DetectionRuleVersionId.class)
@Table(name = "detection_rule_version")
public class DetectionRuleVersionEntity {

    @Id
    @Column(name = "rule_id", nullable = false, length = 36)
    public String ruleId;

    @Id
    @Column(nullable = false)
    public int version;

    @Column(name = "snapshot_json", nullable = false, columnDefinition = "text")
    public String snapshotJson;

    @Column(name = "difference_json", nullable = false, columnDefinition = "text")
    public String differenceJson = "{}";

    @Column(name = "authored_by", nullable = false, length = 120)
    public String authoredBy;

    @Column(name = "change_reason", nullable = false, length = 500)
    public String changeReason;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;
}
