#!/usr/bin/env bash
# Safe local infrastructure startup, including migration and provisioning.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$root/deploy"
export MSYS_NO_PATHCONV=1
bash "$root/docs/keycloak/migrate-compose-data.sh" -f docker-compose.yml
docker compose -f docker-compose.yml up -d
id="$(docker compose -f docker-compose.yml ps -a -q keycloak-user-admin)"
[[ -n "$id" ]] && [[ "$(docker wait "$id")" == 0 ]] || { echo 'Initialisation Keycloak échouée.' >&2; exit 1; }
echo 'Infrastructure et gestion des utilisateurs prêtes. Démarrer Assets : bash deploy/start-assets.sh'
