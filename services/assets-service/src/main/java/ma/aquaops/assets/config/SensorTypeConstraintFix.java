package ma.aquaops.assets.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Hibernate cree une contrainte CHECK sur sensors.type avec les valeurs de l'enum SensorType du moment, et
 * ddl-auto=update ne la met jamais a jour. Une base creee avant les capteurs de qualite de l'eau (PH, TURBIDITY,
 * CHLORINE) refuserait donc ces capteurs. On retire cette contrainte au demarrage : la validation reste faite par
 * l'enum Java (une valeur inconnue est refusee en 400 par l'API).
 */
@Component
public class SensorTypeConstraintFix implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SensorTypeConstraintFix.class);

    private final JdbcTemplate jdbc;

    public SensorTypeConstraintFix(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbc.execute("ALTER TABLE sensors DROP CONSTRAINT IF EXISTS sensors_type_check");
        } catch (RuntimeException e) {
            log.warn("Contrainte sensors_type_check non retiree : {}", e.toString());
        }
    }
}
