CREATE TABLE IF NOT EXISTS anomalies (
    id BIGSERIAL PRIMARY KEY,
    anomaly_id VARCHAR(255) NOT NULL,
    type VARCHAR(255) NOT NULL,
    zone_id INTEGER NOT NULL,
    sensor_id INTEGER,
    status VARCHAR(255) NOT NULL,
    dedup_key VARCHAR(255) NOT NULL,
    measured_at TIMESTAMPTZ,
    detected_at TIMESTAMPTZ NOT NULL,
    resolved_at TIMESTAMPTZ,
    CONSTRAINT uk_anomalies_anomaly_id UNIQUE (anomaly_id)
);

ALTER TABLE anomalies
    ADD COLUMN IF NOT EXISTS rule_id VARCHAR(36),
    ADD COLUMN IF NOT EXISTS rule_version INTEGER,
    ADD COLUMN IF NOT EXISTS severity VARCHAR(10),
    ADD COLUMN IF NOT EXISTS evidence_json TEXT;

CREATE INDEX IF NOT EXISTS idx_anomalies_detected_at
    ON anomalies (detected_at);
CREATE INDEX IF NOT EXISTS idx_anomalies_zone
    ON anomalies (zone_id);
CREATE INDEX IF NOT EXISTS idx_anomalies_dedup_status
    ON anomalies (dedup_key, status);

CREATE TABLE IF NOT EXISTS detection_rule (
    rule_id VARCHAR(36) PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    anomaly_type VARCHAR(80) NOT NULL,
    scope_zone_id INTEGER,
    condition_operator VARCHAR(3) NOT NULL
        CHECK (condition_operator IN ('AND', 'OR')),
    conditions_json TEXT NOT NULL,
    persistence_seconds INTEGER NOT NULL
        CHECK (persistence_seconds >= 0),
    max_condition_skew_seconds INTEGER NOT NULL
        CHECK (max_condition_skew_seconds >= 0),
    severity VARCHAR(10) NOT NULL
        CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    current_version INTEGER NOT NULL DEFAULT 1
        CHECK (current_version >= 1)
);

ALTER TABLE detection_rule
    ADD COLUMN IF NOT EXISTS cooldown_seconds INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS hysteresis_percent DOUBLE PRECISION NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS min_sensors INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

CREATE INDEX IF NOT EXISTS idx_detection_rule_active_scope
    ON detection_rule (enabled, scope_zone_id, anomaly_type);

CREATE TABLE IF NOT EXISTS detection_rule_version (
    rule_id VARCHAR(36) NOT NULL REFERENCES detection_rule (rule_id),
    version INTEGER NOT NULL CHECK (version >= 1),
    snapshot_json TEXT NOT NULL,
    difference_json TEXT NOT NULL DEFAULT '{}',
    authored_by VARCHAR(120) NOT NULL,
    change_reason VARCHAR(500) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (rule_id, version)
);

CREATE TABLE IF NOT EXISTS detection_rule_state (
    id BIGSERIAL PRIMARY KEY,
    rule_id VARCHAR(36) NOT NULL REFERENCES detection_rule (rule_id),
    zone_id INTEGER NOT NULL,
    state VARCHAR(20) NOT NULL
        CHECK (state IN ('NORMAL', 'EN_ATTENTE', 'ACTIVE', 'RETOUR')),
    state_json TEXT NOT NULL DEFAULT '{}',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_detection_rule_state_rule_zone UNIQUE (rule_id, zone_id)
);

CREATE INDEX IF NOT EXISTS idx_detection_rule_state_zone
    ON detection_rule_state (zone_id);
