package ma.aquaops.detection.ruleadmin;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Regle de detection. {@code zoneId} vide : modele par defaut ; sinon surcharge de cette zone.
 * Unicite (code, portee) : une seule regle par code et par zone, et une seule par defaut.
 */
@Entity
@Table(name = "rule_admin_rule",
        uniqueConstraints = @UniqueConstraint(name = "uk_rule_admin_rule_code_scope", columnNames = {"code", "scope_key"}),
        indexes = {
            @Index(name = "idx_rule_admin_rule_zone", columnList = "zone_id"),
            @Index(name = "idx_rule_admin_rule_type", columnList = "type")
        })
public class DetectionRule {

    public static final String DEFAULT_SCOPE = "default";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "code", nullable = false, length = 60)
    public String code;

    /** « default » ou « zone:N » : colonne d'unicite (une colonne nulle ne garantirait pas l'unicite). */
    @Column(name = "scope_key", nullable = false, length = 30)
    public String scopeKey;

    @Column(name = "zone_id")
    public Integer zoneId;

    @Column(name = "name", nullable = false, length = 120)
    public String name;

    @Column(name = "description", length = 1000)
    public String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 30)
    public RuleType type;

    @Column(name = "severity", nullable = false, length = 20)
    public String severity;

    @Column(name = "enabled", nullable = false)
    public boolean enabled;

    /** Parametres au format JSON (RuleSettings). */
    @Column(name = "settings_json", nullable = false, columnDefinition = "text")
    public String settingsJson;

    /** Numero de version metier : 1 a la creation, +1 a chaque modification. Compare a la valeur envoyee par le client. */
    @Column(name = "revision", nullable = false)
    public int revision;

    /** Verrou optimiste JPA : protege contre deux ecritures simultanees. */
    @Version
    @Column(name = "lock_version", nullable = false)
    public long lockVersion;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;

    @Column(name = "updated_by", length = 120)
    public String updatedBy;

    public static String scopeKeyOf(Integer zoneId) {
        return zoneId == null ? DEFAULT_SCOPE : "zone:" + zoneId;
    }

    public boolean isDefault() {
        return zoneId == null;
    }
}
