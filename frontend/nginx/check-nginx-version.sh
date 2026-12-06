#!/bin/sh
# =============================================================================
# AquaOps : controle de la version de nginx dans l'image du frontend (SCRUM-63)
#
# Exige nginx 1.30.x avec x >= 7 : les CVE corrigees en 1.30.7 restent
# corrigees, et une mise a jour Alpine de la meme branche (1.30.8, 1.30.9...)
# ne casse plus la construction. Refuse 1.29.x, 1.31.x et tout format inattendu.
#
# Usage :
#     check-nginx-version.sh              version du binaire installe (nginx -v)
#     check-nginx-version.sh 1.30.8-r0    version donnee (tests), suffixe de
#                                         paquet Alpine -rN accepte
# Comparaison numerique du numero de correctif, jamais lexicographique
# (1.30.10 > 1.30.7).
#
# Lance pendant "docker build" (frontend/Dockerfile, RUN --mount) : il n'est
# pas copie dans l'image. Sortie 0 = version acceptee, 1 = refusee.
# =============================================================================
set -eu

MIN_PATCH=7

if [ "$#" -gt 0 ]; then
    v=$1
else
    # "nginx version: nginx/1.30.8" (sur stderr)
    v=$(nginx -v 2>&1)
    v=${v##*nginx/}
fi
found=$v

refuse() {
    echo "nginx: version [$found] refusee : 1.30.x avec x >= $MIN_PATCH attendu ($1)" >&2
    exit 1
}

# Suffixe de paquet Alpine (-r0, -r12) : uniquement des chiffres apres -r.
case $v in
    *-r*)
        rel=${v##*-r}
        v=${v%-r*}
        case $rel in ''|*[!0-9]*) refuse "suffixe de paquet invalide" ;; esac
        ;;
esac

# Exactement 1.30.<nombre> : ni 1.29.x, ni 1.31.x, ni 1.30.8.1, ni 1.30.8-beta.
case $v in
    1.30.*) patch=${v#1.30.} ;;
    *) refuse "branche differente de 1.30" ;;
esac
case $patch in ''|*[!0-9]*) refuse "numero de correctif invalide" ;; esac

# Zeros en tete retires (08 -> 8) : comparaison entiere en base 10.
while [ "${#patch}" -gt 1 ] && [ "${patch#0}" != "$patch" ]; do patch=${patch#0}; done
[ "$patch" -ge "$MIN_PATCH" ] || refuse "1.30.$MIN_PATCH minimum"

echo "nginx $found : accepte (1.30.x, x >= $MIN_PATCH)"
