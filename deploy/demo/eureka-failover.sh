#!/usr/bin/env bash
# =============================================================================
# AquaOps: Eureka + gateway, stop and restart of one service (TECH Eureka, E5).
#
# Measures, on a real registry and a real gateway:
#   1. before: the service is UP in Eureka and the gateway routes to it (2xx);
#   2. STOP_CMD: every instance seen before leaves the registry within
#      MAX_DEREGISTER seconds (card: 45 s), and what the gateway answers;
#   3. START_CMD: a new instance is UP and the gateway routes again (2xx)
#      within RECOVERY_TIMEOUT seconds.
# Exit 0 only if all three hold. The report is printed and written to REPORT.
#
# Read-only for the registry and the gateway (GET only). The commands that
# stop and start the service are given by the caller: nothing else is touched.
#
# Examples:
#   # local processes
#   STOP_CMD='kill -9 $(cat /tmp/sim.pid)' START_CMD='./start-sim.sh' \
#     bash deploy/demo/eureka-failover.sh
#   # Docker Compose (crash, no deregistration)
#   STOP_CMD='docker kill aquaops-simulator' START_CMD='docker start aquaops-simulator' \
#     bash deploy/demo/eureka-failover.sh
#   # k3s, disposable namespace: the Deployment recreates the pod by itself
#   STOP_CMD='kubectl -n aquaops-rc11 delete pod -l app=simulator --grace-period=0 --force' \
#   START_CMD=':' GATEWAY_URL=http://127.0.0.1:18080 EUREKA_URL=http://127.0.0.1:18761/eureka \
#     bash deploy/demo/eureka-failover.sh
#
# Variables (defaults):
#   EUREKA_URL        http://localhost:8761/eureka
#   GATEWAY_URL       http://localhost:8080
#   APP               SIMULATOR          (Eureka application name, upper case)
#   PROBE_PATH        /api/simulator/scenarios   (GET through the gateway)
#   STOP_CMD, START_CMD   required
#   MAX_DEREGISTER    45                 (seconds, card criterion)
#   RECOVERY_TIMEOUT  180                (seconds)
#   REPORT            docs/preuves/Eureka/failover-<app>.txt
# =============================================================================
set -uo pipefail

EUREKA="${EUREKA_URL:-http://localhost:8761/eureka}"
GATEWAY="${GATEWAY_URL:-http://localhost:8080}"
APP="${APP:-SIMULATOR}"
PROBE="${PROBE_PATH:-/api/simulator/scenarios}"
MAX_DEREGISTER="${MAX_DEREGISTER:-45}"
RECOVERY_TIMEOUT="${RECOVERY_TIMEOUT:-180}"
REPORT="${REPORT:-docs/preuves/Eureka/failover-$(echo "$APP" | tr '[:upper:]' '[:lower:]').txt}"
: "${STOP_CMD:?STOP_CMD is required (how to stop the service)}"
: "${START_CMD:?START_CMD is required (use : if the platform restarts it by itself)}"
PY="$(command -v python3 || command -v python)" || { echo "python3 required" >&2; exit 2; }

now() { date +%s.%N | cut -c1-14; }
elapsed() { awk -v a="$1" -v b="$2" 'BEGIN { printf "%.1f", b - a }'; }

# UP instance ids of APP, one per line ("" if none or registry unreachable).
up_instances() {
    curl -s -m 3 -H 'Accept: application/json' "$EUREKA/apps/$APP" 2> /dev/null | "$PY" -c '
import json, sys
try:
    app = json.load(sys.stdin)["application"]
except Exception:
    sys.exit(0)
inst = app["instance"] if isinstance(app["instance"], list) else [app["instance"]]
for i in inst:
    if i.get("status") == "UP":
        print(i["instanceId"])'
}
gateway_code() { curl -s -o /dev/null -m 5 -w '%{http_code}' "$GATEWAY$PROBE" 2> /dev/null || echo 000; }

mkdir -p "$(dirname "$REPORT")"
exec > >(tee "$REPORT") 2>&1
echo "Eureka failover test, $(date -u +%Y-%m-%dT%H:%M:%SZ)"
echo "registry $EUREKA  gateway $GATEWAY$PROBE  app $APP"
echo "criteria: old instances gone <= ${MAX_DEREGISTER}s; routing back <= ${RECOVERY_TIMEOUT}s"

before="$(up_instances)"
code="$(gateway_code)"
echo "before: UP instances [$(echo $before)]  gateway HTTP $code"
if [ -z "$before" ] || [[ "$code" != 2* ]]; then
    echo "FAILED: the service must be UP and routed before the test"; exit 1
fi

# ---- 2. stop -------------------------------------------------------------------
t0="$(now)"
echo "stop: $STOP_CMD"
bash -c "$STOP_CMD" > /dev/null 2>&1 || echo "  (stop command returned non-zero)"
gone=""; first_gw_error=""; last_gw=""
while :; do
    cur="$(up_instances)"; code="$(gateway_code)"; t="$(elapsed "$t0" "$(now)")"
    [ "$code" = "$last_gw" ] || { echo "  +${t}s gateway HTTP $code"; last_gw="$code"; }
    [ -n "$first_gw_error" ] || [[ "$code" == 2* ]] || first_gw_error="$t"
    still=0
    for id in $before; do grep -qxF "$id" <<< "$cur" && still=1; done
    if [ "$still" = 0 ]; then gone="$t"; break; fi
    awk -v t="$t" -v m="$MAX_DEREGISTER" 'BEGIN { exit !(t > m + 15) }' && break
    sleep 1
done
if [ -z "$gone" ]; then
    echo "FAILED: old instance(s) still in the registry after $(elapsed "$t0" "$(now)")s"; exit 1
fi
echo "old instance(s) left the registry after ${gone}s (criterion <= ${MAX_DEREGISTER}s)"
echo "gateway first non-2xx after ${first_gw_error:-never}s"
dereg_ok=$(awk -v g="$gone" -v m="$MAX_DEREGISTER" 'BEGIN { print (g <= m) ? 1 : 0 }')

# ---- 3. restart ----------------------------------------------------------------
t1="$(now)"
echo "start: $START_CMD"
bash -c "$START_CMD" > /dev/null 2>&1 || echo "  (start command returned non-zero)"
up=""; routed=""
while :; do
    cur="$(up_instances)"; code="$(gateway_code)"; t="$(elapsed "$t1" "$(now)")"
    [ "$code" = "$last_gw" ] || { echo "  +${t}s gateway HTTP $code"; last_gw="$code"; }
    [ -n "$up" ] || [ -z "$cur" ] || { up="$t"; echo "  +${t}s UP again: [$(echo $cur)]"; }
    if [ -n "$up" ] && [[ "$code" == 2* ]]; then routed="$t"; break; fi
    awk -v t="$t" -v m="$RECOVERY_TIMEOUT" 'BEGIN { exit !(t > m) }' && break
    sleep 1
done
if [ -z "$routed" ]; then
    echo "FAILED: routing not back after ${RECOVERY_TIMEOUT}s (UP: ${up:-no})"; exit 1
fi
echo "registered again after ${up}s; gateway routes again (2xx) after ${routed}s"

if [ "$dereg_ok" = 1 ]; then
    echo "RESULT: PASS"
    exit 0
fi
echo "RESULT: FAILED (deregistration slower than ${MAX_DEREGISTER}s)"
exit 1
