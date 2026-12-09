# LIV-05 — Infrastructure, déploiement et sécurité de la chaîne (E5)

Sprint 5-6 fusionné (7 au 31 décembre 2026). Ce document **assemble** la
documentation E5 : il résume, renvoie vers le document détaillé de chaque sujet
(sans le recopier) et consigne les preuves **réellement obtenues**, avec leur
environnement et leur commit. Ce qui n'a pas été exécuté est écrit comme tel.

Cartes E5 couvertes : SCRUM-56 / NFR-09 (k3s et Terraform, vérifié par RC-11),
[TECH] Serveur Eureka et routage de la passerelle, [TECH] SCA, [TECH] IaC,
[TECH] LIV-05 ; et le déploiement automatique de test SCRUM-55 / NFR-08
(Sprint 4, prérequis du sprint).

| Sujet | Document détaillé |
| --- | --- |
| Docker Compose (développement et VM de test) | [deploy/README.md](../deploy/README.md) |
| VM de test, compte `aquaops-deploy`, wrapper | [deploy/README.md](../deploy/README.md) § « Environnement de test sur la VM » et § 7 |
| Terraform (piles, secrets, RC-11, services) | [deploy/terraform/README.md](../deploy/terraform/README.md) |
| k3s sur la VM (installation, mémoire, sauvegarde) | [deploy/k3s/README.md](../deploy/k3s/README.md) |
| Hôte k3s et runner de déploiement k3s | [deploy/vm/README-k3s-runner.md](../deploy/vm/README-k3s-runner.md) |
| Eureka (serveur, clients, délais) | [services/eureka-server/README.md](../services/eureka-server/README.md), [services/gateway/README.md](../services/gateway/README.md) |
| SCA, IaC, SBOM, ZAP | [docs/security-scans.md](security-scans.md) |
| Recette RC-01 à RC-11 | [docs/recette.md](recette.md), [docs/recette-compte-rendu.md](recette-compte-rendu.md) |

---

## 1. Architecture

```mermaid
flowchart LR
  subgraph Client
    B[Navigateur]
  end
  subgraph Plateforme["k3s ou Docker Compose"]
    GW[gateway :8080<br/>Spring Cloud Gateway<br/>profil eureka, lb://]
    EU[(eureka :8761)]
    TE[telemetry :8081]
    AS[assets :8082]
    DE[detection :8083]
    IN[incidents :8084]
    NO[notifications :8085]
    SI[simulator :8086]
    KC[Keycloak :8180]
    K[(Kafka)]
    PG[(PostgreSQL)]
  end
  B -->|HTTP ou HTTPS| GW
  B -->|OIDC| KC
  GW -->|lb://service| TE & AS & DE & IN & NO & SI
  TE & AS & DE & IN & NO & SI & GW -. inscription / registre .-> EU
  SI -->|mesures HTTP + clé| GW
  TE -->|sensor-readings| K
  K --> DE -->|anomaly-detected| K
  K --> IN -->|incident-events| K
  K --> NO
  TE & AS & DE & IN & NO --> PG
```

- **Passerelle** : point d'entrée unique, préfixes `/api/<service>/**`
  inchangés. Profil `eureka` : chaque route vers `lb://<nom Eureka>` ; sans ce
  profil, adresses fixes `*_URL` (Docker Compose de test).
- **Eureka** : registre unique (exigence de l'enseignant). Les appels HTTP
  passent par lui ; Kafka n'est pas concerné.
- **Kafka** : 3 topics, contrats dans `contracts/events/*.json`.

### Docker Compose

| Fichier | Usage | Services |
| --- | --- | --- |
| `deploy/docker-compose.yml` | poste de développement (build local) | infrastructure + services ; Eureka avec `--profile eureka` |
| `deploy/test/compose.yml` | VM de test, **images GHCR exactes** (tag = SHA complet, aucun build) | 7 services Java |
| `deploy/test/compose.infra.yml` | VM de test | PostgreSQL, Kafka, Keycloak, création des bases (`postgres-databases`, sort en 0) |

Sur la VM, seule la passerelle publie un port (`127.0.0.1:8080` par défaut).
Santé : chaque image Java a un HEALTHCHECK sur `/actuator/health`. Délai de
grâce porté à 180 s dans `compose.yml` (PR #209) : sans lui, une dépendance de
`simulator` pouvait passer `unhealthy` au démarrage simultané des 7 JVM et
`docker compose up` s'arrêtait (simulator laissé à l'état `Created`, § 9).

### VM de test et runner auto-hébergé

| Élément | Valeur |
| --- | --- |
| VM | AquaOps-Test, Ubuntu 24.04, 8 Go |
| Runner | `aquaops-e5-test-02`, étiquette `aquaops-e5-test`, compte `aquaops-runner` (sans Docker, sans sudo général) |
| Seule règle sudo | lancer `/usr/local/sbin/aquaops-deploy <SHA> <heure du push>` sous `aquaops-deploy` |
| Wrapper | vérifie que le SHA est sur `main` et que le `publish.yml` **de ce commit** dit `DEPLOY_TEST 'on'`, `GHCR_PUBLISH 'on'`, `TRIVY_EXIT_CODE '1'` ; extrait les fichiers de déploiement **de ce commit** ; lance `deploy-test.sh` (projet `aquaops-test`, `compose.infra.yml`, `/etc/aquaops/test.env`) |
| État | `/var/lib/aquaops-deploy/state/` : `deployed-sha` (dernier **succès**), `previous-sha`, `history.log` (une ligne par tentative) |

Attention (constaté le 3/12) : `deployed-sha` est le dernier **succès**, pas
forcément ce qui tourne. Une tentative échouée laisse les conteneurs créés par
elle. Toujours vérifier avec `docker ps` (§ 7).

### Kubernetes k3s et Terraform

Deux piles Terraform, lancées **uniquement** par `deploy/terraform/tf.sh`
(état hors du dépôt, kubeconfig hors du dépôt, `destroy` refusé sauf `rc11`) :

| Pile | Contenu | Environnements |
| --- | --- | --- |
| `cluster` | modules du cluster (cert-manager), jamais détruite par RC-11 | `cluster` |
| `environment` | namespace, quota, LimitRange, secrets (variables), PostgreSQL, Kafka et topics, Keycloak, Eureka, 7 services, ConfigMap des routes de la passerelle, Ingress | `test`, `rc11` (jetable, RC-11) |

- `telemetry` et `assets` réutilisent les manifestes de E2 (`deploy/k8s/`),
  avec la surcouche de sécurité E5 (uid 999, racine en lecture seule,
  `/tmp` en `emptyDir`, pas de jeton de compte de service).
- Images : construites et analysées par le pipeline, publiées sur GHCR,
  importées dans k3s (`deploy/k3s/import-images.sh`), jamais `latest`.
- NetworkPolicy : `deploy/k3s/network-policies.yml` (E6, SCRUM-64).

### Pipeline GitHub Actions

| Workflow | Déclenchement | Rôle | Bloque |
| --- | --- | --- | --- |
| `ci.yml` | PR vers `main` ; appelé par `publish.yml` | tests Maven (dont intégration PostgreSQL) et Angular | tout test rouge |
| `gitleaks.yml` | PR, push `main` | secrets dans le code | secret détecté |
| `semgrep.yml` | PR, push `main` | SAST (E3) | règles du projet |
| `security.yml` | PR, push `main`, lundi, manuel | SCA et IaC (§ 6) | CRITICAL / CVSS ≥ 9 |
| `zap.yml` | PR et push touchant `frontend/`, lundi | DAST du frontend (E4) | alerte HIGH |
| `publish.yml` (« Images ») | push `main`, manuel | CI + Gitleaks, build des images, Trivy bloquant, SBOM CycloneDX, publication GHCR (tag = SHA), puis déploiement de test si `DEPLOY_TEST 'on'` | Trivy CRITICAL, SBOM invalide |
| `k3s-deploy.yml` | **manuel uniquement** (préparé), variable `K3S_DEPLOY=on` | import des images et `tf.sh apply` sur k3s, retour arrière auto | — |

**Publication GHCR** : `ghcr.io/fatii-elb/aquaops/<image>:<SHA complet>`,
uniquement depuis `main`, uniquement si Trivy est bloquant
(`TRIVY_EXIT_CODE '1'`) ; jamais de tag `latest`.

**Déploiement automatique de test : actuellement désactivé.**
`DEPLOY_TEST: 'off'` sur `main` depuis la PR #210 (`ff44170`), pour que
l'équipe fusionne sans modifier les conteneurs de la VM. Vérifié : runs Images
47667200947 (`91fcf3a`) et 47710297259 (`e47b222`, 06/12, publication GHCR
réussie), job « Deploy to test VM » **Skipped**.
Le wrapper refuse en plus tout commit dont `publish.yml` ne dit pas `'on'`.

---

## 2. Eureka et passerelle

- Serveur : auto-préservation désactivée, éviction toutes les 5 s, pas de
  cache de lecture (`services/eureka-server/src/main/resources/application.yml`).
- Clients : inscription par IP, identifiant unique par pod
  (`<nom>:<ip>:<port>`), bail de 15 s renouvelé toutes les 5 s, registre relu
  toutes les 5 s, cache du répartiteur désactivé dans la passerelle.
- Écarts corrigés dans ce sprint (PR à fusionner, § 10) :
  - `incidents-service` et `notifications-service` gardaient le bail par
    défaut (90 s) : alignés sur 15 s (branche
    `fix/eureka-lease-incidents-notifications`) ;
  - sur k3s, `detection`, `incidents` et `notifications` ne recevaient pas
    `EUREKA_ENABLED` / `EUREKA_URL` ; `rc11` ne routait que `assets` par
    Eureka : corrigé, les 6 routes passent par `lb://` avec les images
    `e47b222` (branche `feature/SCRUM-56-eureka-all-routes`) ;
  - même branche : depuis T-13 (`3705bde`), l'API `incidents` valide les
    jetons Keycloak, mais ni `deploy/test/compose.yml` ni Terraform ne lui
    passaient `KEYCLOAK_ISSUER_URI` (repli sur `localhost:8180`, injoignable
    depuis un conteneur) : ajouté, comme pour `detection`.

### Scénario arrêt / redémarrage

`deploy/demo/eureka-failover.sh` : mesure sur un vrai registre et une vraie
passerelle (lecture seule, commandes d'arrêt et de démarrage fournies) :

```bash
# k3s, namespace jetable (le Deployment recrée le pod)
STOP_CMD='kubectl -n aquaops-rc11 delete pod -l app=simulator --grace-period=0 --force' \
START_CMD=':' EUREKA_URL=http://127.0.0.1:18761/eureka GATEWAY_URL=http://127.0.0.1:18080 \
  bash deploy/demo/eureka-failover.sh
```

Résultat local (§ 8) : sortie du registre en **29,5 s** (critère 45 s), routage
rétabli 24,6 s après le redémarrage. Constat : entre l'arrêt brutal et
l'éviction, la passerelle répond **500** (elle route encore vers l'instance
morte), puis 503. Pas de nouvelle tentative ni de disjoncteur dans la
passerelle : limite connue (§ 11).

---

## 3. Procédures de déploiement

### VM de test (Docker Compose)

1. **Automatique** (quand `DEPLOY_TEST: 'on'`) : chaque push sur `main` →
   « Images » → job « Deploy to test VM » sur `aquaops-e5-test-02`.
2. **Manuel** (administrateur, même chemin que le pipeline) :
   ```bash
   printf '%s\n%s\n' "$TOKEN" "$GH_USER" \
     | sudo -u aquaops-deploy /usr/local/sbin/aquaops-deploy <SHA complet> "$(date +%s)"
   ```
   `aquaops-deploy check <SHA>` (même entrée standard) vérifie tout sans
   toucher aux conteneurs.

Règles apprises (§ 9) : ne jamais relancer (« Re-run ») le déploiement d'un
commit dépassé ; annuler les jobs en file quand la VM est éteinte ; une relance
garde l'heure du push d'origine (mesure NFR-08 faussée).

### k3s

```bash
export KUBE_CONFIG_PATH=~/.kube/aquaops-k3s.yaml       # hors du dépôt, mode 600
deploy/terraform/tf.sh environment rc11 init
deploy/k3s/import-images.sh <SHA complet, 40 car.>    # images GHCR du commit dans k3s
deploy/terraform/tf.sh environment rc11 plan  -var services_image_tag=<SHA>
deploy/terraform/tf.sh environment rc11 apply -var services_image_tag=<SHA>
```

Pipeline : `k3s-deploy.yml` (manuel, `K3S_DEPLOY=on`), qui appelle
`import-images.sh` puis `deploy-services.sh` via le wrapper
`aquaops-k3s-deploy` de l'hôte.

## 4. Procédures de vérification

```bash
# VM de test : images exactes, santé, dernier résultat
docker ps -a --filter label=com.docker.compose.project=aquaops-test \
  --format '{{.Label "com.docker.compose.service"}}  {{.Image}}  {{.Status}}'
sudo -u aquaops-deploy tail -n 3 /var/lib/aquaops-deploy/state/history.log
curl -fsS http://127.0.0.1:8080/actuator/health          # passerelle UP

# k3s
kubectl -n aquaops-rc11 get deploy,pods -o wide
kubectl -n aquaops-rc11 get cm gateway-routes -o yaml     # routes lb:// ou fixes
bash deploy/demo/check-eureka.sh                          # services UP dans Eureka
```

## 5. Retour arrière contrôlé

| Environnement | Méthode | Attention |
| --- | --- | --- |
| VM de test | redéployer le SHA de `previous-sha` avec le wrapper (§ 3) | le wrapper applique le **compose de ce commit** : un ancien commit ramène aussi son ancienne configuration (cas du 3/12 : `MANAGEMENT_HEALTH_MAIL_ENABLED` absent) |
| k3s (pipeline) | automatique : `deploy-services.sh` réapplique le SHA précédent si la vérification échoue | images du SHA précédent encore importées |
| k3s (manuel) | `tf.sh environment <env> apply -var services_image_tag=<SHA précédent>` | avec `rc11.tfvars`, des images antérieures aux clients Eureka (`01434e2`) exigent `gateway_eureka_routes = ["assets"]` |

---

## 6. SCA et sécurité de l'IaC

Détail, exceptions et commandes locales : [docs/security-scans.md](security-scans.md).

| Contrôle | Outil (épinglé par digest) | Bloque |
| --- | --- | --- |
| IaC | Trivy config 0.76.2 sur `deploy/` (Terraform évalué avec `rc11.tfvars`, manifestes, Dockerfiles) | CRITICAL |
| IaC | Checkov 3.4.0 sur `deploy/terraform` et `deploy/k8s` | liste `CHECKOV_HARD_FAIL` (conteneur privilégié, espaces de l'hôte, élévation de privilèges, capacités, hostPort, socket Docker, SYS_ADMIN) |
| SCA Java | Trivy sur les 9 jars | CRITICAL corrigeable |
| SCA Java | OWASP Dependency-Check 13 (NVD, clé `NVD_API_KEY`) | CVSS ≥ 9 ; analyse incomplète = échec |
| SCA frontend | Trivy sur `frontend/package-lock.json` (job `sca-npm`, branche `feature/TECH-sca-frontend-npm`) | CRITICAL corrigeable |
| Images | Trivy dans `publish.yml` + SBOM CycloneDX par image | CRITICAL |
| Secrets | Gitleaks | tout secret |

---

## 7. RC-11 : destruction et reconstruction

Principe : RC-11 ne vise **jamais** l'environnement utilisé, mais le namespace
jetable `aquaops-rc11` ; `tf.sh` refuse `destroy` sur `test` et `cluster`.
Procédure complète : [deploy/terraform/README.md](../deploy/terraform/README.md) § 4.

```bash
export KUBE_CONFIG_PATH=~/.kube/aquaops-k3s.yaml
kubectl get ns aquaops -o jsonpath='{.metadata.uid}'; echo           # 0. UID du namespace de test, à noter
deploy/k3s/import-images.sh e47b2220a45bfb3b5b90a0cb526c91ef7875c3f3   # images de rc11.tfvars (GHCR)
deploy/terraform/tf.sh environment rc11 apply -auto-approve            # 1. état de départ
time AQUAOPS_CONFIRM_DESTROY=rc11 deploy/terraform/tf.sh environment rc11 destroy -auto-approve  # 2.
time deploy/terraform/tf.sh environment rc11 apply -auto-approve       # 3. reconstruction
kubectl -n aquaops-rc11 wait --for=condition=Available deploy --all --timeout=600s
deploy/terraform/tf.sh environment rc11 plan -detailed-exitcode        # 4. code 0 = aucun écart
kubectl get ns aquaops -o jsonpath='{.metadata.uid}'; echo           # 5. même UID : test inchangé
```

Statut : mesuré dans un **bac à sable** (k3s v1.37.2, 16/11/2026) : destruction
54 s, reconstruction 294 s, Deployments disponibles à 310 s, 13 pods sans
redémarrage, plan suivant sans écart. **Non exécuté sur la VM** : RC-11 n'est
pas encore une preuve NFR-09 (le README le dit aussi).

---

## 8. Preuves obtenues

| Test | Environnement | Commit | Résultat réel | Fichier / exécution |
| --- | --- | --- | --- | --- |
| Déploiement automatique de test (NFR-08) | VM AquaOps-Test, runner `aquaops-e5-test-02` | `fffbcdc` | SUCCESS : 7 services Java healthy en 44 s, simulator démarré automatiquement, passerelle UP, déploiement 436 s ; **push → sain 1290 s > 1200 s** | run Images 47659857585 (tentative 2 : « Build telemetry » avait échoué en 13 s au `mvnw package` de la tentative 1 et a été relancé) |
| Déploiement automatique de test | VM | `cb54e6b` | SUCCESS, 104 s (2/12, 18:31 UTC) | `history.log` de la VM |
| Déploiement désactivé | GitHub Actions | `91fcf3a`, `e47b222` | « Deploy to test VM » Skipped ; publication GHCR réussie (`e47b222`) | runs Images 47667200947, 47710297259 |
| Configuration de déploiement (branche Eureka, rebasée sur `e47b222`) | local, Terraform 1.17.3, Compose 5.5.1, images Trivy/Checkov de la CI | `265b3ee` | `fmt -check` et `validate` OK ; `compose config` OK, `incidents` reçoit `KEYCLOAK_ISSUER_URI` ; `test-compose-healthcheck.sh` OK ; Trivy config 0 CRITICAL ; Checkov code 0, Terraform 190 réussis / 0 échec | branche `feature/SCRUM-56-eureka-all-routes` |
| Bail Eureka 15 s (incidents) | local, `mvnw test` | `07dafbe` (rebasée sur `e47b222`) | 187 tests, 0 échec, 1 ignoré | branche `fix/eureka-lease-incidents-notifications` |
| Job `sca-npm` (rebasé sur `e47b222`) | local, image Trivy de la CI | `ec03113` | lockfile réel : 63 paquets, 0 CRITICAL, code 0 ; avec minimist 1.2.5 : code 1 | branche `feature/TECH-sca-frontend-npm` |
| Analyses SCA et IaC | GitHub Actions | `ff44170` | Dependency-Check, Trivy jars, IaC : success | run Security 47665270284 ; planifié 46449864644 (30/11) |
| Terraform statique | local, Terraform 1.17.3 (Docker) | `b44bde4` | `fmt -check` et `validate` OK (2 piles) ; sur `main`, `fmt -check` échouait (`environment/main.tf`) | branche `feature/SCRUM-56-eureka-all-routes` |
| IaC | local, images de la CI | `b44bde4` | Trivy config : 0 CRITICAL (4 HIGH, 10 MEDIUM, 10 LOW) ; Checkov : Terraform 190 réussis, 0 échec ; aucun contrôle bloquant | idem |
| SCA bloque une dépendance vulnérable | local, image Trivy de la CI | `ff44170` | log4j-core 2.14.1 : code 1 (CVE-2021-44228/45046) ; npm minimist 1.2.5 : code 1 (CVE-2021-44906) ; `package-lock.json` réel : 0 HIGH/CRITICAL, 63 paquets | `docs/preuves/SCA/sca-blocage-2026-12-06.txt` (branche SCA) |
| Eureka : arrêt brutal et redémarrage | local, jars réels (eureka, passerelle profil `eureka`, simulator) | `b44bde4` | sortie du registre 29,5 s (≤ 45 s) ; routage rétabli 24,6 s ; PASS | `docs/preuves/Eureka/failover-simulator-local.txt` |
| Eureka : service inscrit | local | — | ASSETS-SERVICE UP (18/11) | `docs/preuves/Eureka/eureka-registre.txt` |
| RC-11 | bac à sable k3s | voir README | destruction 54 s, reconstruction 310 s | `deploy/terraform/README.md` § 4 et § 8 |
| Santé de notifications sans SMTP | local, tests Spring | `cb54e6b` | contrôle `mail` actif : 503 ; désactivé : 200, base toujours vérifiée ; groupes liveness/readiness : 200 | `MailHealthTest` (branche `fix/nfr08-notifications-health`) |
| Simulator laissé `Created` | local, Compose 5.5.1 | — | reproduit : `dependency failed to start: ... is unhealthy` ; corrigé par `start_period` 180 s | PR #209 |

## 9. Incidents rencontrés et dépannage

| Symptôme | Cause démontrée | Correction |
| --- | --- | --- |
| notifications `unhealthy`, 503, `ConnectException` dans `SMTPTransport` | `spring-boot-starter-mail` ajoute un contrôle `mail` à `/actuator/health` ; aucun SMTP sur la VM | `MANAGEMENT_HEALTH_MAIL_ENABLED=false` dans `deploy/test/compose.yml` (PR #195) |
| Conteneurs en `3253fab` alors que `deployed-sha` = `cb54e6b` | job de déploiement d'un ancien commit relancé, resté en file ~19 h (VM éteinte), exécuté au redémarrage | ne pas relancer d'anciens runs ; annuler les jobs en file |
| simulator `Created`, échec à « start containers » | dépendance `service_healthy` (gateway/telemetry) passée `unhealthy` au-delà de 60 s + 6 × 10 s | `start_period: 180s` (PR #209) |
| zap-frontend en échec sur les PR | contrôle `grep -q "1.30.7"` alors qu'Alpine installe 1.30.8 | contrôle numérique 1.30.x ≥ 7 (`frontend/nginx/check-nginx-version.sh`) |
| push → sain 1290 s | « Build telemetry » : coupure réseau au `mvnw package` (seul le téléchargement avait 3 tentatives) | 3 tentatives aussi pour `package` (branche `fix/nfr08-java-build-retry`, non poussée) |
| `terraform fmt -check` en échec sur `main` | alignement cassé dans `environment/main.tf` | `terraform fmt` (branche Eureka) |
| `incidents` refuserait tout jeton une fois déployé (VM, k3s) | T-13 lit `KEYCLOAK_ISSUER_URI`, que le déploiement ne passait pas | variable ajoutée dans `compose.yml` et Terraform (branche Eureka) |

## 10. Critères d'acceptation (Sprint 5-6, E5)

| Carte | Critère | Statut | Preuve ou manque |
| --- | --- | --- | --- |
| [TECH] Eureka | registre accessible, extrait de configuration publié | PASS | `services/eureka-server/README.md`, image analysée |
| [TECH] Eureka | `/api/...` routé via Eureka | PASS en local (simulator) ; PARTIEL sur k3s | k3s : seul `assets` en `lb://` sur `main` ; les 6 routes après fusion de la branche Eureka et RC-11 |
| [TECH] Eureka | service arrêté hors du registre en 45 s ; identifiant unique par pod | PASS en local (29,5 s) ; incidents et notifications après fusion | `failover-simulator-local.txt` ; à rejouer sur k3s |
| [TECH] SCA | Dependency-Check dans le pipeline, échec sur CRITICAL | PARTIEL | job actif et vert sur `main` ; blocage prouvé localement pour Trivy ; preuve Dependency-Check sur GitHub à lancer (§ 11) |
| [TECH] IaC | Trivy config / Checkov dans le pipeline, rapport, 0 CRITICAL | PASS | run Security 47665270284 ; local 0 CRITICAL |
| SCRUM-56 | cluster répond à `kubectl` pour l'équipe | à confirmer | dépend de l'accès réel à l'hôte k3s |
| SCRUM-56 | `terraform apply` crée l'environnement ; tous les pods prêts | PARTIEL | bac à sable uniquement |
| SCRUM-56 | un commit sur `main` déploie sur k3s sans action manuelle | BLOQUÉ | `k3s-deploy.yml` manuel par choix ; activation = décision explicite |
| SCRUM-56 / RC-11 | destruction puis recréation sans action manuelle | PARTIEL | bac à sable : 54 s / 310 s ; non exécuté sur l'hôte réel |
| LIV-05 | guide de déploiement, schéma, documentation assemblée | PARTIEL | document complet ; critère « un membre suit le guide sans aide » à faire par le relecteur (E1) |
| NFR-08 (prérequis) | commit sur `main` déployé et sain en moins de 1200 s | ÉCART | fonctionnement prouvé (`fffbcdc`) ; 1290 s mesurées |

## 11. Limites et éléments non validés

- **NFR-08** : 1290 s mesurées (budget 1200 s) ; cause : un build relancé.
  Non re-mesuré : le déploiement automatique est désactivé.
- **k3s** : aucune exécution de `k3s-deploy.yml` (0 run) ; RC-11 et le
  scénario Eureka non rejoués sur l'hôte k3s réel.
- **Dependency-Check** : blocage sur dépendance vulnérable non encore montré
  sur GitHub (branche jetable `test/sca-vulnerable-dependency` prête, à lancer
  par `gh workflow run security.yml --ref test/sca-vulnerable-dependency`,
  sans PR, puis supprimer la branche).
- **Passerelle** : réponses 500 pendant la fenêtre d'éviction (≤ 30 s) quand
  une instance meurt sans se désinscrire.
- **NetworkPolicy** (E6, namespace `aquaops`) : `simulator` n'a pas de sortie
  autorisée vers Eureka alors qu'il s'y inscrit.
- **dashboard-service** : absent de Terraform ; sur k3s, `/api/dashboard`
  n'a pas d'instance (carte T-19 du sprint suivant).
- **notifications-service, tests locaux Windows** : 6 erreurs (table
  `notification_read` absente de la base de test locale), identiques avec et
  sans modification ; la CI (Linux, PostgreSQL) est verte.
