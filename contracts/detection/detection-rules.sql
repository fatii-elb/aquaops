-- Reference PostgreSQL schema for T-01.

CREATE TABLE IF NOT EXISTS anomalies (
    id BIGSERIAL PRIMARY KEY,
    anomaly_id VARCHAR(255) NOT NULL UNIQUE,
    type VARCHAR(255) NOT NULL,
    zone_id INTEGER NOT NULL,
    sensor_id INTEGER,
    rule_id VARCHAR(36),
    rule_version INTEGER,
    severity VARCHAR(10),
    evidence_json TEXT,
    status VARCHAR(255) NOT NULL,
    dedup_key VARCHAR(255) NOT NULL,
    measured_at TIMESTAMPTZ,
    detected_at TIMESTAMPTZ NOT NULL,
    resolved_at TIMESTAMPTZ
);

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
    cooldown_seconds INTEGER NOT NULL DEFAULT 0
        CHECK (cooldown_seconds >= 0),
    hysteresis_percent DOUBLE PRECISION NOT NULL DEFAULT 0
        CHECK (hysteresis_percent >= 0 AND hysteresis_percent <= 50),
    min_sensors INTEGER NOT NULL DEFAULT 1
        CHECK (min_sensors >= 1 AND min_sensors <= 100),
    max_condition_skew_seconds INTEGER NOT NULL
        CHECK (max_condition_skew_seconds >= 0),
    severity VARCHAR(10) NOT NULL
        CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    current_version INTEGER NOT NULL DEFAULT 1
        CHECK (current_version >= 1),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_detection_rule_active_scope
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
    UNIQUE (rule_id, zone_id)
);
