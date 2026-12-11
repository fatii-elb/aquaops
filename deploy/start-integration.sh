#!/usr/bin/env bash
# Use the existing integration environment and Compose configuration, with safe migration first.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$root/deploy/integration"
export MSYS_NO_PATHCONV=1
bash "$root/docs/keycloak/migrate-compose-data.sh" -f docker-compose.integration.yml
docker compose -f docker-compose.integration.yml up -d --build
