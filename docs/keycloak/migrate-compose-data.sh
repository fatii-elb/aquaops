#!/usr/bin/env bash
# Call before compose up when adding the first persistent H2 volume.
# Never delete a container or overwrite a non-empty destination.
set -euo pipefail
export MSYS_NO_PATHCONV=1
compose=(docker compose "$@")
old="$("${compose[@]}" ps -a -q keycloak)"
[[ -n "$old" ]] || exit 0
[[ "$old" != *$'\n'* ]] || { echo 'Migration Keycloak : plusieurs conteneurs, arrêt.' >&2; exit 1; }
mount="$(docker inspect --format '{{range .Mounts}}{{if eq .Destination "/opt/keycloak/data"}}{{.Type}}:{{.Name}}{{end}}{{end}}' "$old")"
project="$(docker inspect --format '{{index .Config.Labels "com.docker.compose.project"}}' "$old")"
[[ "$project" =~ ^[a-z0-9][a-z0-9_-]*$ ]] || { echo 'Projet Compose invalide.' >&2; exit 1; }
volume="${project}_keycloakdata"
backup="${project}_keycloak_backup_${old:0:12}"
if [[ "$mount" == "volume:$volume" ]]; then exit 0; fi
[[ -z "$mount" ]] || { echo 'Migration refusée : montage Keycloak existant non reconnu.' >&2; exit 1; }
# Refuse ambiguous data mounts, e.g. external database or entire data directory.
other="$(docker inspect --format '{{range .Mounts}}{{if eq .Destination "/opt/keycloak/data/h2"}}{{.Destination}}{{end}}{{end}}' "$old")"
[[ -z "$other" ]] || { echo 'Migration refusée : stockage Keycloak externe.' >&2; exit 1; }
# Pull before stopping. Same image as the provisioning service.
docker image inspect python:3.13.18-slim-bookworm@sha256:f0fa218d5b06f9b9235024fa061cde2cb141f726de52134471053d2d9b5324a3 >/dev/null 2>&1 || docker pull python:3.13.18-slim-bookworm@sha256:f0fa218d5b06f9b9235024fa061cde2cb141f726de52134471053d2d9b5324a3 >/dev/null
docker volume create --label "com.docker.compose.project=$project" --label "com.docker.compose.volume=keycloakdata" "$volume" >/dev/null
docker volume create --label "aquaops.migration.project=$project" --label "aquaops.migration.source=$old" "$backup" >/dev/null
running="$(docker inspect --format '{{.State.Running}}' "$old")"
# Restore the original running container if the copy fails.
restore() { if [[ "$running" == true ]]; then docker start "$old" >/dev/null || true; fi; }
trap restore EXIT
if [[ "$running" == true ]]; then docker stop -t 60 "$old" >/dev/null; fi
[[ "$(docker inspect --format '{{.State.ExitCode}}' "$old")" != 137 ]] || { echo 'Migration refusée : arrêt non propre de Keycloak.' >&2; exit 1; }
# The image's Python extracts only regular files / directories; reject links,
# traversal and existing target data. H2 is copied only while Keycloak is stopped.
script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
docker cp "$old:/opt/keycloak/data/h2/." - | docker run --rm -i --network none --security-opt no-new-privileges:true \
    --cap-drop ALL --cap-add CHOWN --cap-add DAC_OVERRIDE --cap-add FOWNER \
    --mount "type=volume,source=$volume,target=/data" --mount "type=volume,source=$backup,target=/backup" \
    python:3.13.18-slim-bookworm@sha256:f0fa218d5b06f9b9235024fa061cde2cb141f726de52134471053d2d9b5324a3 python -c "$(cat "$script_dir/copy-keycloak-data.py")"
trap - EXIT
echo "Données H2 copiées ; sauvegarde indépendante : $backup. Ancien conteneur arrêté, non supprimé."
