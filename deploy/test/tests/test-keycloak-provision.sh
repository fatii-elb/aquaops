#!/usr/bin/env bash
# Real Keycloak, disposable project only. Never uses the developer's realm or published ports.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
cd "$root"
export MSYS_NO_PATHCONV=1
unset COMPOSE_FILE COMPOSE_PROJECT_NAME COMPOSE_PROFILES COMPOSE_ENV_FILES COMPOSE_REMOVE_ORPHANS
project="aquaops-kc-smoke-$(date +%s)-$RANDOM"
compose=(docker compose -p "$project" -f deploy/test/compose.keycloak-smoke.yml)
[[ -z "$(docker ps -aq --filter "label=com.docker.compose.project=$project")" ]] || { echo 'Projet de test déjà existant.' >&2; exit 1; }
[[ -z "$(docker volume ls -q --filter "label=com.docker.compose.project=$project")" ]] || { echo 'Volumes de test déjà existants.' >&2; exit 1; }
export AQUAOPS_SMOKE_ADMIN_PASSWORD="$(openssl rand -hex 32)"
export AQUAOPS_SMOKE_AUDIT_SECRET="$(openssl rand -hex 32)"
cleanup() { "${compose[@]}" down -v >/dev/null 2>&1 || true; }
trap cleanup EXIT
"${compose[@]}" config --quiet
"${compose[@]}" up -d keycloak-user-admin
id="$("${compose[@]}" ps -a -q keycloak-user-admin)"
[[ -n "$id" ]] && [[ "$(docker wait "$id")" == 0 ]] || { echo 'Premier provisionnement en échec.' >&2; "${compose[@]}" logs keycloak-user-admin >&2; exit 1; }
first="$("${compose[@]}" run --rm --no-deps -T keycloak-user-admin python /bootstrap/smoke-user-admin.py create)"
[[ "$first" =~ ^[0-9a-f]{64}$ ]] || { echo 'Empreinte de test invalide.' >&2; exit 1; }
"${compose[@]}" up -d --force-recreate keycloak
# Reuse validated secret even with invalid bootstrap credentials.
"${compose[@]}" run --rm --no-deps -T -e KEYCLOAK_ADMIN_PASSWORD=invalid-smoke-fixture keycloak-user-admin
second="$("${compose[@]}" run --rm --no-deps -T keycloak-user-admin python /bootstrap/smoke-user-admin.py check)"
[[ "$first" == "$second" ]] || { echo 'Le secret a changé.' >&2; exit 1; }
echo 'KEYCLOAK SMOKE OK : installation, rôles, accès API, recréation, compte et secret conservés.'
