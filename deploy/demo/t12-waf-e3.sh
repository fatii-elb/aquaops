#!/usr/bin/env bash
# T-12 (E3) : vérification du Dashboard et des Notifications DERRIÈRE LE WAF en mode blocage.
# Trois volets, tous passés par l'unique point d'entrée (WAF ModSecurity v3 + OWASP CRS) :
#   A. Trafic légitime : chaque appel du Dashboard et du centre de Notifications passe (aucun faux positif 403),
#      y compris PUT/DELETE « lu / non lu » et le flux SSE (ouverture < 3 s, commentaire keepalive reçu après 20 s :
#      pas de mise en tampon et délai de lecture suffisant à travers le WAF).
#   B. Authentification toujours exigée derrière le WAF : sans jeton 401, flux sans ticket 401, ticket rejoué 401.
#   C. Attaques bloquées par le WAF (403) sur les paramètres E3 : injection SQL, XSS, traversée de chemin,
#      injection de commande, méthode TRACE. L'application répondrait 200 ou 400 à ces requêtes : un 403 vient du WAF.
# Aucune donnée n'est créée ; l'état lu / non lu de la notification testée est remis comme avant.
#
# Prérequis : pile lancée derrière le WAF en mode blocage (SecRuleEngine On), mots de passe définitifs des utilisateurs.
# Usage (Git Bash ou Linux) :
#   BASE_URL=https://aquaops.local PWD_OPERATEUR1=... PWD_TECHNICIEN1=... bash deploy/demo/t12-waf-e3.sh
#   Certificat auto-signé : CURL_OPTS=-k ; Keycloak ailleurs que BASE_URL : KEYCLOAK_URL=...
#   Jeton déjà obtenu (navigateur, MFA) : TOKEN=eyJ... (le volet technicien est alors sauté)
# Rapport : docs/preuves/T-12/waf-e3.txt ; code de sortie = nombre d'écarts.

BASE="${BASE_URL:-https://localhost}"
KC="${KEYCLOAK_URL:-$BASE}/realms/aquaops/protocol/openid-connect/token"
RAPPORT="${RAPPORT:-docs/preuves/T-12/waf-e3.txt}"
SSE_ATTENTE="${SSE_ATTENTE:-26}"   # > NOTIFICATIONS_HEARTBEAT_MS (20 s) : le keepalive doit arriver
read -r -a OPTS <<< "${CURL_OPTS:-}"
ECARTS=0
mkdir -p "$(dirname "$RAPPORT")"
: > "$RAPPORT"
ligne() { echo "$1"; echo "$1" >> "$RAPPORT"; }

jeton() {
  curl -s "${OPTS[@]}" -X POST "$KC" -d "client_id=admin-cli" -d "grant_type=password" -d "username=$1" --data-urlencode "password=$2" \
    | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'
}

# code HTTP d'une requête ; $1 = méthode, $2 = chemin (déjà encodé), $3 = jeton (facultatif)
code() {
  if [ -n "$3" ]; then
    curl -s "${OPTS[@]}" -o /dev/null -w "%{http_code}" -X "$1" -H "Authorization: Bearer $3" "$BASE$2"
  else
    curl -s "${OPTS[@]}" -o /dev/null -w "%{http_code}" -X "$1" "$BASE$2"
  fi
}

# $1 = libellé, $2 = attendu (liste « 200|204 »), $3 = obtenu
verifier() {
  if [[ "$3" =~ ^($2)$ ]]; then ligne "  [OK]    $1 : $3"; else ligne "  [ÉCART] $1 : $3 (attendu $2)"; ECARTS=$((ECARTS+1)); fi
}

ligne "T-12 WAF (E3) : $(date -u +%Y-%m-%dT%H:%M:%SZ), point d'entrée $BASE"

TOK="${TOKEN:-}"
if [ -z "$TOK" ]; then
  if [ -z "${PWD_OPERATEUR1:-}" ]; then ligne "operateur1 : ni TOKEN ni PWD_OPERATEUR1 : NON TESTÉ"; exit 1; fi
  TOK=$(jeton operateur1 "$PWD_OPERATEUR1")
  if [ -z "$TOK" ]; then ligne "operateur1 : jeton impossible à obtenir (Keycloak bloqué par le WAF ? mot de passe ?) : NON TESTÉ"; exit 1; fi
fi

TO=$(date -u +%Y-%m-%dT%H:%M:%SZ)
FROM=$(date -u -d '-6 hours' +%Y-%m-%dT%H:%M:%SZ 2> /dev/null || date -u -v-6H +%Y-%m-%dT%H:%M:%SZ)

ligne "A. Trafic légitime (aucun faux positif)"
verifier "Dashboard : vue d'ensemble"                 200 "$(code GET /api/dashboard/overview "$TOK")"
verifier "Dashboard : vue filtrée (zone, criticité, période)" 200 \
  "$(code GET "/api/dashboard/overview?zoneId=1&severity=CRITICAL&from=$FROM&to=$TO" "$TOK")"
verifier "Dashboard : capteurs"                       200 "$(code GET /api/dashboard/sensors "$TOK")"
verifier "Dashboard : série PRESSURE"                 200 "$(code GET "/api/dashboard/series?type=PRESSURE&points=120&from=$FROM&to=$TO" "$TOK")"
verifier "Notifications : liste paginée et triée"     200 "$(code GET "/api/notifications?page=0&size=20&sort=occurredAt,desc" "$TOK")"
verifier "Notifications : recherche et filtres"       200 \
  "$(code GET "/api/notifications?q=fuite%20zone%203&severity=CRITICAL&severity=HIGH&read=false&category=INCIDENT" "$TOK")"
verifier "Notifications : résumé (KPI et cloche)"     200 "$(code GET /api/notifications/summary "$TOK")"

LISTE=$(curl -s "${OPTS[@]}" -H "Authorization: Bearer $TOK" "$BASE/api/notifications?page=0&size=1")
ID=$(echo "$LISTE" | sed -n 's/.*"content":\[{"id":\([0-9]*\).*/\1/p')
if [ -n "$ID" ]; then
  ETAIT_LUE=no; echo "$LISTE" | grep -q '"read":true' && ETAIT_LUE=yes
  verifier "Notifications : détail #$ID"              200 "$(code GET "/api/notifications/$ID" "$TOK")"
  verifier "Notifications : PUT marquer lue"          200 "$(code PUT "/api/notifications/$ID/read" "$TOK")"
  verifier "Notifications : DELETE marquer non lue"   200 "$(code DELETE "/api/notifications/$ID/read" "$TOK")"
  [ "$ETAIT_LUE" = yes ] && code PUT "/api/notifications/$ID/read" "$TOK" > /dev/null   # état remis
else
  ligne "  [--]    Notifications : aucune notification visible, lu / non lu non testés (lancer un scénario d'abord)"
fi

# Flux temps réel : ticket (POST avec jeton), puis SSE avec le ticket seul dans l'URL.
ticket() {
  curl -s "${OPTS[@]}" -X POST -H "Authorization: Bearer $TOK" "$BASE/api/notifications/stream-ticket" \
    | sed -n 's/.*"value":"\([^"]*\)".*/\1/p'
}
T1=$(ticket)
if [ -z "$T1" ]; then
  verifier "Flux : ticket obtenu" 200 "$(code POST /api/notifications/stream-ticket "$TOK")"
else
  ligne "  [OK]    Flux : ticket obtenu"
  SSE=$(mktemp)
  curl -s "${OPTS[@]}" -N --max-time "$SSE_ATTENTE" -H "Accept: text/event-stream" \
    -w "\n#http=%{http_code} #premier_octet=%{time_starttransfer}\n" "$BASE/api/notifications/subscribe?ticket=$T1" > "$SSE" 2> /dev/null
  HTTP=$(sed -n 's/.*#http=\([0-9]*\).*/\1/p' "$SSE")
  TTFB=$(sed -n 's/.*#premier_octet=\([0-9.,]*\).*/\1/p' "$SSE" | tr ',' '.')
  verifier "Flux : ouverture à travers le WAF" 200 "$HTTP"
  if grep -q '^:connecte' "$SSE" && awk -v t="$TTFB" 'BEGIN { exit !(t + 0 < 3) }'; then
    ligne "  [OK]    Flux : premier message reçu en ${TTFB} s (< 3 s, pas de mise en tampon)"
  else
    ligne "  [ÉCART] Flux : premier message absent ou tardif (${TTFB:-?} s) : mise en tampon par le WAF ?"; ECARTS=$((ECARTS+1))
  fi
  if grep -q '^:keepalive' "$SSE"; then
    ligne "  [OK]    Flux : keepalive reçu après 20 s (connexion longue tenue par le WAF)"
  else
    ligne "  [ÉCART] Flux : aucun keepalive en $SSE_ATTENTE s (délai de lecture du WAF trop court ?)"; ECARTS=$((ECARTS+1))
  fi
  rm -f "$SSE"
  verifier "Flux : ticket rejoué refusé" 401 "$(code GET "/api/notifications/subscribe?ticket=$T1")"
fi

ligne "B. Authentification exigée derrière le WAF"
verifier "Dashboard sans jeton"                        401 "$(code GET /api/dashboard/overview)"
verifier "Notifications sans jeton"                    401 "$(code GET /api/notifications)"
verifier "Flux sans ticket"                            401 "$(code GET /api/notifications/subscribe)"
if [ -n "${PWD_TECHNICIEN1:-}" ] && [ -z "${TOKEN:-}" ]; then
  TT=$(jeton technicien1 "$PWD_TECHNICIEN1")
  verifier "Technicien : Dashboard (lecture, 4 rôles)" 200 "$(code GET /api/dashboard/overview "$TT")"
  verifier "Technicien : ses notifications"            200 "$(code GET /api/notifications "$TT")"
  verifier "Technicien : journal d'audit refusé"       403 "$(code GET /api/notifications/audit "$TT")"
fi

ligne "C. Attaques bloquées par le WAF (403)"
verifier "Injection SQL dans la recherche"   403 "$(code GET "/api/notifications?q=%27%20OR%201%3D1--" "$TOK")"
verifier "Injection SQL UNION"               403 "$(code GET "/api/notifications?q=1%20UNION%20SELECT%20password%20FROM%20users" "$TOK")"
verifier "XSS dans la recherche"             403 "$(code GET "/api/notifications?q=%3Cscript%3Ealert(1)%3C%2Fscript%3E" "$TOK")"
verifier "Traversée de chemin (type)"        403 "$(code GET "/api/dashboard/overview?type=..%2F..%2F..%2Fetc%2Fpasswd" "$TOK")"
verifier "Injection de commande (série)"     403 "$(code GET "/api/dashboard/series?type=PRESSURE%3Bcat%20%2Fetc%2Fpasswd" "$TOK")"
verifier "XSS dans le ticket du flux"        403 "$(code GET "/api/notifications/subscribe?ticket=%3Cscript%3Ealert(1)%3C%2Fscript%3E")"
verifier "Méthode TRACE"                     "403|405" "$(code TRACE /api/dashboard/overview "$TOK")"

if [ "$ECARTS" -eq 0 ]; then ligne "Résultat : conforme (Dashboard et Notifications fonctionnent derrière le WAF en blocage)"; else ligne "Résultat : $ECARTS écart(s)"; fi
echo "Rapport : $RAPPORT"
exit "$ECARTS"
