-- Reference PostgreSQL schema for T-01.
-- The existing `anomalies` table is managed by detection-service JPA.

CREATE TABLE detection_rule (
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
        CHECK (current_version >= 1),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_detection_rule_active_scope
    ON detection_rule (enabled, scope_zone_id, anomaly_type);

CREATE TABLE detection_rule_version (
    rule_id VARCHAR(36) NOT NULL REFERENCES detection_rule (rule_id),
    version INTEGER NOT NULL CHECK (version >= 1),
    snapshot_json TEXT NOT NULL,
    difference_json TEXT NOT NULL DEFAULT '{}',
    authored_by VARCHAR(120) NOT NULL,
    change_reason VARCHAR(500) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (rule_id, version)
);

CREATE TABLE detection_rule_state (
    id BIGSERIAL PRIMARY KEY,
    rule_id VARCHAR(36) NOT NULL REFERENCES detection_rule (rule_id),
    zone_id INTEGER NOT NULL,
    state VARCHAR(20) NOT NULL
        CHECK (state IN ('NORMAL', 'EN_ATTENTE', 'ACTIVE', 'RETOUR')),
    state_json TEXT NOT NULL DEFAULT '{}',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (rule_id, zone_id)
);

ALTER TABLE anomalies
    ADD COLUMN IF NOT EXISTS rule_id VARCHAR(36),
    ADD COLUMN IF NOT EXISTS rule_version INTEGER,
    ADD COLUMN IF NOT EXISTS severity VARCHAR(10),
    ADD COLUMN IF NOT EXISTS evidence_json TEXT;
