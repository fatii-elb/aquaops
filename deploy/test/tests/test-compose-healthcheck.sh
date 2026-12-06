#!/usr/bin/env bash
# Checks the health settings of deploy/test/compose.yml as Compose resolves them
# (no Docker daemon needed, dummy values only, nothing started):
#   - the 7 Java services get start_period >= 180s (NFR-08: "up" must not stop
#     on a slow JVM start, which left simulator "Created");
#   - and ONLY that: no test, interval, timeout, retries or "disable" override,
#     so the HEALTHCHECK of deploy/docker/spring-service.Dockerfile still applies;
#   - simulator still waits for gateway and telemetry to be healthy.
# Run from the repository root:  bash deploy/test/tests/test-compose-healthcheck.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
cat > "$TMP/test.env" <<'EOF'
DB_HOST=db
DB_USER=dummy
DB_PASSWORD=dummy
KAFKA_BOOTSTRAP_SERVERS=kafka:9092
KEYCLOAK_ISSUER_URI=http://keycloak:8180/realms/aquaops
SIMULATOR_API_KEY=dummy
KEYCLOAK_ADMIN=dummy
KEYCLOAK_ADMIN_PASSWORD=dummy
KEYCLOAK_AUDIT_CLIENT_SECRET=dummy
EOF

IMAGE_TAG=0000000000000000000000000000000000000000 docker compose -p aquaops-test \
    -f "$ROOT/deploy/test/compose.yml" -f "$ROOT/deploy/test/compose.infra.yml" \
    --env-file "$TMP/test.env" config --format json > "$TMP/config.json"

PY="$(command -v python3 || command -v python)" || { echo "python3 required" >&2; exit 2; }
"$PY" - "$TMP/config.json" <<'EOF'
import json, re, sys
services = json.load(open(sys.argv[1]))["services"]
java = ["gateway", "telemetry", "assets", "detection", "incidents", "notifications", "simulator"]
fails = []

def seconds(d):
    m = re.fullmatch(r"(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?", d or "")
    return sum(int(v or 0) * k for v, k in zip(m.groups(), (3600, 60, 1))) if m and d else 0

for s in java:
    hc = services[s].get("healthcheck") or {}
    extra = sorted(set(hc) - {"start_period"})
    ok = seconds(hc.get("start_period")) >= 180 and not extra
    print(("  PASS  " if ok else "  FAIL  ") + f"{s}: healthcheck {hc}")
    if not ok:
        fails.append(s)

deps = services["simulator"].get("depends_on", {})
for d in ("gateway", "telemetry"):
    ok = deps.get(d, {}).get("condition") == "service_healthy"
    print(("  PASS  " if ok else "  FAIL  ") + f"simulator depends on {d}: {deps.get(d)}")
    if not ok:
        fails.append("simulator->" + d)

print(f"RESULT: {'OK' if not fails else 'FAILED ' + ', '.join(fails)}")
sys.exit(1 if fails else 0)
EOF
