# T-12 · Stabilisation de E3 (Dashboard et Notifications)

Responsable E3 · Relecteur E4 · Gel fonctionnel le 29 janvier : seuls des correctifs.

## 1. Non-régression exécutée

Branche de test locale = `main` + PR #203 (T-11) + PR #205 (T-10) fusionnées (aucun conflit), JDK 21, PostgreSQL.

| Périmètre | Résultat |
|---|---|
| Frontend Angular (Vitest) | 59 fichiers, 463 tests, tous verts ; `ng build` OK ; `npm audit --omit=dev` : 0 vulnérabilité |
| dashboard-service | 17 tests verts |
| notifications-service | 44 tests verts (dont les 2 nouveaux tests de concurrence) |
| incidents-service (paquet stats inclus) | 165 tests verts (1 ignoré, déjà présent) |
| detection-service (paquet stats inclus) | 159 tests verts (2 ignorés, déjà présents) |
| telemetry-service (paquet stats inclus) | 63 tests verts |
| gateway (route `/api/dashboard`) | 15 tests verts |

## 2. Bugs corrigés

| # | Constat | Correction | Pull request |
|---|---|---|---|
| B1 | Pipeline : le job « SCA (Trivy, service jars) » échoue sur la PR T-10 : `expected 8 jars, found 9: incomplete`. dashboard-service est le 9e service. Il bloquerait `main` après fusion. | Contrôles de complétude Trivy et Dependency-Check à 9 jars / 9 services ; `docs/security-scans.md` aligné. | sur la PR #205 |
| B2 | Notifications : deux « marquer lu » simultanés du même utilisateur (double clic, cloche et page ouvertes) heurtent l'index unique `(notification_id, user_id)` : la seconde requête répond **500**. Même chose pour « Tout marquer comme lu » si une notification du lot est lue en même temps. | Insertion dans sa propre transaction, un doublon veut dire « déjà lue » ; le lot en conflit est relu au tour suivant. Test `NotificationReadConcurrencyTests` (échoue avant, passe après). | sur la PR #203 |

## 3. Vulnérabilités (contrôles du pipeline)

| Contrôle | État sur le périmètre E3 |
|---|---|
| Semgrep, Gitleaks, Trivy config / Checkov | verts sur #203 et #205 |
| ZAP (frontend) | rouge sur #203 et #205 : l'image nginx attendue (1.30.7) n'est plus servie par Alpine. **Corrigé par la PR #204** (nginx 1.30.8), à fusionner avant #203 et #205. |
| Trivy (jars) | 0 CRITICAL ; 85 HIGH réparties sur tous les services (jackson-core / jackson-databind, lz4-java, snappy-java), non bloquantes selon la règle du projet (CRITICAL corrigeable bloque). Voir écart E1. |
| Dependency-Check | non exécuté sur les PR (clé NVD absente des PR, comportement prévu) ; à relire sur `main` après fusion. |

## 4. Vérification derrière le WAF en mode blocage

Script : `deploy/demo/t12-waf-e3.sh` (rapport `docs/preuves/T-12/waf-e3.txt`). Tout passe par l'unique point d'entrée :

- **A. Trafic légitime** : Dashboard (vue d'ensemble, filtres, capteurs, série), Notifications (liste, recherche, filtres, résumé, détail, PUT/DELETE lu/non lu), ticket du flux, flux SSE ouvert en moins de 3 s et keepalive reçu après 20 s (pas de mise en tampon, délai de lecture suffisant), ticket rejoué refusé.
- **B. Authentification** : 401 sans jeton et sans ticket ; technicien : Dashboard 200, audit 403.
- **C. Attaques** : injection SQL, XSS, traversée de chemin, injection de commande et TRACE bloquées (403/405).

```bash
BASE_URL=https://<point-d-entrée> CURL_OPTS=-k PWD_OPERATEUR1=... PWD_TECHNICIEN1=... bash deploy/demo/t12-waf-e3.sh
```

À exécuter sur l'environnement de test dès que le WAF de E5 est en mode blocage ; joindre le rapport ici.

## 5. Écarts résiduels consignés

| # | Écart | Responsable / suite |
|---|---|---|
| E1 | 85 HIGH Trivy (Jackson 2.21.5 / 3.1.5, lz4-java 1.10.1, snappy-java 1.1.10.7) dans tous les jars, dashboard-service et notifications-service compris. Correctifs publiés en amont. | Montée de version Spring Boot commune à tous les services (E5), plutôt qu'une surcharge par service. |
| E2 | Le WAF doit autoriser **PUT** et **DELETE** (`/api/notifications/{id}/read`) : la liste par défaut de CRS (`GET HEAD POST OPTIONS`) les bloquerait. Le volet A du script le vérifie. | E5 (configuration `ALLOWED_METHODS`). |
| E3 | Les endpoints `stats` ajoutés dans telemetry-service et incidents-service n'exigent pas de jeton au niveau du service, comme le reste de ces deux services aujourd'hui ; protégés par le WAF, le réseau interne et dashboard-service. | Propriétaires de ces services ; hors gel fonctionnel. |
| E4 | Tickets du flux et clients SSE gardés en mémoire : notifications-service doit rester à 1 réplique (documenté dans son README). | Limite connue, acceptée pour la démonstration. |
| E5 | Avertissement de budget du bundle Angular (765 kB pour 500 kB) : déjà présent sur `main` (773 kB), non bloquant. | Équipe frontend, après la livraison. |

## 6. Démonstration (part E3)

1. Dashboard : KPI, filtres zone / période / criticité, clic vers la page associée, actualisation automatique.
2. Scénario fuite : l'incident critique apparaît dans la cloche et la page Notifications en 3 s au plus.
3. Marquer lu / non lu, « Tout marquer comme lu » ; un autre utilisateur garde son propre état de lecture.
4. Rejeu de `t12-waf-e3.sh` devant le jury : trafic légitime vert, attaques bloquées.
