#!/usr/bin/env bash
# Start only assets-service; the provisioning container keeps admin credentials out of Java.
set -euo pipefail
set +x # Never trace a secret assignment, even if invoked with bash -x.
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# Start infrastructure, migrate if necessary, and wait for validated credentials.
bash "$root/deploy/start-local.sh"
cd "$root/deploy"
export MSYS_NO_PATHCONV=1
compose=(docker compose -f docker-compose.yml)
keycloak_port="$("${compose[@]}" port keycloak 8180)"
postgres_port="$("${compose[@]}" port postgres 5432 | head -n 1)"
keycloak_port="${keycloak_port##*:}"
postgres_port="${postgres_port##*:}"
[[ "$keycloak_port" =~ ^[0-9]+$ && "$postgres_port" =~ ^[0-9]+$ ]] || { echo 'Ports locaux introuvables.' >&2; exit 1; }
export KEYCLOAK_BASE_URL="${KEYCLOAK_BASE_URL:-http://localhost:$keycloak_port}"
export KEYCLOAK_ISSUER_URI="${KEYCLOAK_ISSUER_URI:-$KEYCLOAK_BASE_URL/realms/aquaops}"
export ASSETS_DB_URL="${ASSETS_DB_URL:-jdbc:postgresql://localhost:$postgres_port/aquaops_assets}"
# Read from a read-only volume in an isolated temporary container. Disable the
# logging driver: the attached output is captured, never written to Docker logs.
id="$("${compose[@]}" ps -a -q keycloak-user-admin)"
volume="$(docker inspect --format '{{range .Mounts}}{{if eq .Destination "/run/aquaops-user-admin"}}{{.Name}}{{end}}{{end}}' "$id")"
[[ "$volume" =~ ^[a-zA-Z0-9][a-zA-Z0-9_.-]*$ ]] || { echo 'Volume de secret introuvable.' >&2; exit 1; }
KEYCLOAK_USER_ADMIN_CLIENT_SECRET="$(docker run --rm --network none --log-driver none --read-only --cap-drop ALL --security-opt no-new-privileges:true --mount "type=volume,source=$volume,target=/run/aquaops-user-admin,readonly" python:3.13.18-slim-bookworm@sha256:f0fa218d5b06f9b9235024fa061cde2cb141f726de52134471053d2d9b5324a3 python -c 'from pathlib import Path; print(Path("/run/aquaops-user-admin/KEYCLOAK_USER_ADMIN_CLIENT_SECRET").read_text(), end="")')"
[[ -n "$KEYCLOAK_USER_ADMIN_CLIENT_SECRET" ]] || { echo 'Secret technique absent.' >&2; exit 1; }
export KEYCLOAK_USER_ADMIN_CLIENT_SECRET
unset KEYCLOAK_ADMIN KEYCLOAK_ADMIN_PASSWORD AQUAOPS_PROVISION_ADMIN_TOKEN
# MSYS_NO_PATHCONV is only necessary for Docker arguments.
unset MSYS_NO_PATHCONV
cd "$root/services/assets-service"
exec bash ./mvnw spring-boot:run "$@"
