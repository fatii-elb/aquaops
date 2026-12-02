# Dynamic detection rules

The detection service loads rule definitions from `detection_rule`, validates
them, and refreshes its in-memory cache every 10 seconds by default. Definitions
and condition fields follow
[`contracts/detection/rule.v1.schema.json`](../contracts/detection/rule.v1.schema.json);
the reference PostgreSQL schema is in
[`contracts/detection/detection-rules.sql`](../contracts/detection/detection-rules.sql).
Flyway applies the versioned schema in
`services/detection-service/src/main/resources/db/migration` on startup.
Existing non-empty detection databases are baselined at version 0 so the
additive migration can preserve and extend the current `anomalies` table.

On an empty database, the service creates the default leak, low-level, and pump
rules. It also stores a snapshot of each active version in
`detection_rule_version`. Rule evaluation state is persisted per rule and zone
in `detection_rule_state`; emitted anomalies include the rule ID, version,
severity, and evidence. Conditions use sliding windows per sensor, and
rule-level `minSensors` can require a sensor quorum in the same zone.
`hysteresisPercent` sets the return boundary, while `cooldownSeconds` prevents
immediate reactivation after recovery.

There is not yet a rule-management HTTP API. A rule change must be made through
the database and should be treated as a versioned change: increment
`current_version`, save a matching snapshot and change reason, then verify the
service has loaded it. Invalid refreshes are logged and the previous valid cache
is retained.

## Verification and demonstration

From `services/detection-service`, run:

```powershell
.\mvnw.cmd test
```

The suite includes dynamic leak evaluation, recovery, persisted rule state,
Kafka publication, calibration, low-level and pump scenarios, and silence
detection. The leak calibration replays the labeled cases in
`src/test/resources/calibration-scenarios.csv`, sweeps pressure/flow thresholds
and persistence, and writes the candidate results to
`target/calibration-report.csv`. The same dataset also checks labeled low-level
and pump-state cases; silence behavior is covered by its dedicated detector
tests. Contract tests validate the valid and invalid examples under
`contracts/detection/examples`. PostgreSQL migration tests use Testcontainers;
they are skipped automatically when Docker is unavailable. The calibration
also evaluates the load-peak false-positive case and writes per-zone metrics to
`target/calibration-report-by-zone.csv`.

For a deployed demonstration, confirm the detection service is healthy and
connected to Kafka/PostgreSQL, send the readings from the existing RC-01 demo
flow, then inspect the emitted anomaly for `ruleId`, `ruleVersion`, `severity`,
and `evidence`. The default rule configuration is only a starting point; the
included calibration data is synthetic and is not a substitute for field
validation.
