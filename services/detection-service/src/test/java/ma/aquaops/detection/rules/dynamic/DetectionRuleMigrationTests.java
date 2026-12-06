package ma.aquaops.detection.rules.dynamic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class DetectionRuleMigrationTests {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:18.6");

    @Test
    void createsDetectionSchemaOnAnEmptyDatabase() throws Exception {
        migrate(POSTGRES.getJdbcUrl(), "public");

        try (Connection connection = open(POSTGRES.getJdbcUrl());
                Statement statement = connection.createStatement();
                ResultSet tables = statement.executeQuery("""
                        SELECT count(*)
                        FROM information_schema.tables
                        WHERE table_schema = 'public'
                          AND table_name IN (
                              'anomalies',
                              'detection_rule',
                              'detection_rule_version',
                              'detection_rule_state')
                        """)) {
            assertTrue(tables.next());
            assertEquals(4, tables.getInt(1));
        }
    }

    @Test
    void upgradesAnExistingAnomaliesTableAndPreservesItsRows() throws Exception {
        String schema = "legacy_detection";
        try (Connection connection = open(POSTGRES.getJdbcUrl());
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA " + schema);
            statement.execute("SET search_path TO " + schema);
            statement.execute("""
                    CREATE TABLE anomalies (
                        id BIGSERIAL PRIMARY KEY,
                        anomaly_id VARCHAR(255) NOT NULL UNIQUE,
                        type VARCHAR(255) NOT NULL,
                        zone_id INTEGER NOT NULL,
                        sensor_id INTEGER,
                        status VARCHAR(255) NOT NULL,
                        dedup_key VARCHAR(255) NOT NULL,
                        measured_at TIMESTAMPTZ,
                        detected_at TIMESTAMPTZ NOT NULL,
                        resolved_at TIMESTAMPTZ)
                    """);
            statement.execute("""
                    INSERT INTO anomalies (
                        anomaly_id, type, zone_id, status, dedup_key, detected_at)
                    VALUES ('existing-1', 'LEAK_SUSPECTED', 3, 'OPEN',
                            'LEAK_SUSPECTED:3', CURRENT_TIMESTAMP)
                    """);
            statement.execute("""
                    CREATE TABLE detection_rule (
                        rule_id VARCHAR(36) PRIMARY KEY,
                        name VARCHAR(120) NOT NULL,
                        anomaly_type VARCHAR(80) NOT NULL,
                        scope_zone_id INTEGER,
                        condition_operator VARCHAR(3) NOT NULL,
                        conditions_json TEXT NOT NULL,
                        persistence_seconds INTEGER NOT NULL,
                        max_condition_skew_seconds INTEGER NOT NULL,
                        severity VARCHAR(10) NOT NULL,
                        enabled BOOLEAN NOT NULL DEFAULT TRUE,
                        current_version INTEGER NOT NULL DEFAULT 1)
                    """);
        }

        String schemaUrl = POSTGRES.getJdbcUrl() + "&currentSchema=" + schema;
        migrate(schemaUrl, schema);

        try (Connection connection = open(schemaUrl);
                Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery("""
                        SELECT anomaly_id, rule_id
                        FROM legacy_detection.anomalies
                        WHERE anomaly_id = 'existing-1'
                        """)) {
            assertTrue(row.next());
            assertEquals("existing-1", row.getString("anomaly_id"));
            assertNull(row.getString("rule_id"));
        }
        try (Connection connection = open(schemaUrl);
                Statement statement = connection.createStatement();
                ResultSet columns = statement.executeQuery("""
                        SELECT count(*)
                        FROM information_schema.columns
                        WHERE table_schema = 'legacy_detection'
                          AND table_name = 'detection_rule'
                          AND column_name IN (
                              'cooldown_seconds',
                              'hysteresis_percent',
                              'min_sensors',
                              'created_at',
                              'updated_at')
                        """)) {
            assertTrue(columns.next());
            assertEquals(5, columns.getInt(1));
        }
    }

    private static void migrate(String jdbcUrl, String schema) {
        Flyway.configure()
                .dataSource(jdbcUrl, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .schemas(schema)
                .defaultSchema(schema)
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .load()
                .migrate();
    }

    private static Connection open(String jdbcUrl) throws Exception {
        return DriverManager.getConnection(
                jdbcUrl, POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
