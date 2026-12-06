package ma.aquaops.detection.ruleadmin;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Bornes de surete d'une grandeur : toute valeur de regle hors de [minValue, maxValue] est refusee (400). */
@Entity
@Table(name = "rule_bounds")
public class RuleBounds {

    /** PRESSURE, FLOW ou LEVEL. */
    @Id
    @Column(name = "quantity", length = 20)
    public String quantity;

    @Column(name = "min_value", nullable = false)
    public double minValue;

    @Column(name = "max_value", nullable = false)
    public double maxValue;

    /** Persistance minimale (secondes) imposee aux regles de seuil sur cette grandeur. */
    @Column(name = "min_duration_seconds", nullable = false)
    public long minDurationSeconds;

    @Column(name = "unit", length = 20)
    public String unit;
}
