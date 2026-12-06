#!/bin/sh
# Tests de nginx/check-nginx-version.sh (sans Docker) :
#     sh frontend/nginx/tests/test-check-nginx-version.sh
# Sortie 0 si tous les cas donnent le resultat attendu.
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
CHECK="$HERE/../check-nginx-version.sh"
pass=0
fail=0

expect() {   # expect <accept|refuse> <version>
    if sh "$CHECK" "$2" > /dev/null 2>&1; then got=accept; else got=refuse; fi
    if [ "$got" = "$1" ]; then
        pass=$((pass + 1)); echo "  PASS  $2 -> $got"
    else
        fail=$((fail + 1)); echo "  FAIL  $2 -> $got (attendu : $1)"
    fi
}

# Cas demandes
expect refuse 1.30.6-r0
expect accept 1.30.7-r0
expect accept 1.30.8-r0
expect accept 1.30.10-r0
expect refuse 1.31.0-r0
# Sans suffixe (sortie de "nginx -v") et autres releases de paquet
expect accept 1.30.7
expect accept 1.30.8
expect accept 1.30.8-r12
# Autres branches et bornes
expect refuse 1.29.9-r0
expect refuse 1.29.99
expect refuse 1.31.7
expect refuse 1.30.0
expect refuse 1.3.7
expect refuse 1.300.7
expect refuse 2.30.7
# Formats invalides (ancien grep : sous-chaine, "." = n'importe quel caractere)
expect refuse 1.30.8.1
expect refuse 1.30.8-beta
expect refuse 1.30.8-rc1
expect refuse 1.30.8-r
expect refuse 1.30.8-r0x
expect refuse 1x30x8
expect refuse 1.30.
expect refuse 1.30.x
expect refuse ""
# Zero en tete : comparaison numerique, pas de base octale
expect accept 1.30.08
expect refuse 1.30.06

# Mode sans argument : version lue avec "nginx -v" (doublure dans le PATH)
fake=$(mktemp -d)
trap 'rm -rf "$fake"' EXIT
for case in "1.30.8 accept" "1.30.6 refuse" "1.31.0 refuse"; do
    ver=${case% *}; want=${case#* }
    printf '#!/bin/sh\necho "nginx version: nginx/%s" >&2\n' "$ver" > "$fake/nginx"
    chmod +x "$fake/nginx"
    if PATH="$fake:$PATH" sh "$CHECK" > /dev/null 2>&1; then got=accept; else got=refuse; fi
    if [ "$got" = "$want" ]; then
        pass=$((pass + 1)); echo "  PASS  nginx -v -> nginx/$ver -> $got"
    else
        fail=$((fail + 1)); echo "  FAIL  nginx -v -> nginx/$ver -> $got (attendu : $want)"
    fi
done

echo "RESULT: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
