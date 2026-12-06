package ma.aquaops.detection.ruleadmin;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/** Version immuable d'une regle : instantane complet, differences, auteur, motif, date. Jamais modifiee ni supprimee. */
@Entity
@Table(name = "rule_admin_version",
        uniqueConstraints = @UniqueConstraint(name = "uk_rule_admin_version", columnNames = {"rule_id", "revision"}),
        indexes = @Index(name = "idx_rule_admin_version_rule", columnList = "rule_id"))
public class DetectionRuleVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "rule_id", nullable = false)
    public Long ruleId;

    @Column(name = "revision", nullable = false)
    public int revision;

    /** CREATE, UPDATE, ENABLE, DISABLE ou RESTORE. */
    @Column(name = "change_type", nullable = false, length = 20)
    public String changeType;

    @Column(name = "snapshot_json", nullable = false, columnDefinition = "text")
    public String snapshotJson;

    @Column(name = "diff_json", nullable = false, columnDefinition = "text")
    public String diffJson;

    @Column(name = "author", nullable = false, length = 120)
    public String author;

    @Column(name = "author_role", length = 30)
    public String authorRole;

    @Column(name = "reason", nullable = false, length = 500)
    public String reason;

    /** Pour RESTORE : numero de la version dont les valeurs ont ete reprises. */
    @Column(name = "restored_from")
    public Integer restoredFrom;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;
}
