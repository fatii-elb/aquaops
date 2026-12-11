# Administration des comptes métier depuis AquaOps

Le panneau Administration → Utilisateurs et rôles utilise `/api/assets/users` via la Gateway et assets-service. Keycloak reste la source de vérité. Aucun mot de passe de la console ni secret de service n'est envoyé au frontend. L'API est désactivée fonctionnellement (503) tant que son secret n'est pas configuré.

## Installation automatique (développement local)

Depuis la racine du dépôt, avec Docker Desktop/Engine et Java 21 :

```bash
bash deploy/start-assets.sh
```

Ce lanceur démarre l'infrastructure Compose si nécessaire, attend le service
`keycloak-user-admin` et lance Assets avec le secret technique validé. Les autres
services Java et Angular gardent leur procédure habituelle. Il n'y a aucun client
à créer dans la console, aucun rôle à attribuer ni secret à copier.

Pour démarrer uniquement l'infrastructure : `bash deploy/start-local.sh`.
Le provisionneur est un conteneur ponctuel ; un état `Exited (0)` est normal.
En cas d'échec : `docker compose -f deploy/docker-compose.yml logs keycloak-user-admin`.

Ports officiels : Keycloak 8180, PostgreSQL 5432, Assets 8082. Les variables
`KEYCLOAK_HOST_PORT` et `POSTGRES_HOST_PORT` permettent d'adapter le port hôte
sans modifier le dépôt. Le lanceur déduit les URL d'Assets des ports publiés,
sauf si `KEYCLOAK_BASE_URL`, `KEYCLOAK_ISSUER_URI` ou `ASSETS_DB_URL` sont déjà
exportées. Les autres services et le frontend doivent utiliser le même issuer.

### Installation existante : préserver les comptes

Ne pas lancer `docker compose down`, `down -v` ou un `up` direct avec le nouveau
fichier Compose avant migration de l'ancien conteneur H2. Faire une sauvegarde
indépendante et prévoir une interruption Keycloak lors du premier démarrage.
`start-local.sh` appelle `migrate-compose-data.sh` : arrêt propre du seul
Keycloak du projet, copie H2 vers un volume nommé et une sauvegarde Docker
séparée, refus d'écraser des volumes non vides. En cas d'échec de copie, il tente
un redémarrage de l'ancien conteneur ; ne pas supprimer de volume pour débloquer
une migration refusée. Si le démarrage suivant échoue, conserver la sauvegarde
et faire intervenir le responsable de déploiement. Une fois la migration
validée, `down` conserve les comptes et `down -v` les détruit.

### Fonctionnement et sécurité

- Le provisionneur attend le realm `aquaops`, crée le client confidentiel
  `aquaops-user-admin` avec un secret aléatoire et sans flux interactif, et
  attribue `manage-users` et `view-realm` du client `realm-management`.
- Il contrôle les rôles réellement présents dans le jeton et les accès REST,
  active le thème AquaOps, et publie le secret seulement après ces contrôles.
  Un client déjà compatible est réutilisé, jamais dupliqué ou tourné implicitement.
- Le secret reste dans Keycloak et dans un volume Docker réservé au provisionneur
  et à Assets. En Compose intégration/VM, Assets le lit via `configtree:` en
  lecture seule. Le lanceur local le transmet seulement à son processus Java.
  Aucun secret réel n'est versionné, imprimé ou fourni au frontend.
- Au premier démarrage, le provisionneur utilise le compte bootstrap Keycloak
  configuré pour cet environnement. Le compte métier `admin1` ne reçoit aucun
  droit de console. Le mot de passe bootstrap n'est jamais transmis à Assets.
  Après le premier démarrage, la réutilisation du secret validé ne nécessite plus
  de connexion bootstrap. Le mode local `start-dev` avec les valeurs par défaut
  est réservé au développement ; Keycloak est publié uniquement sur localhost.
- Après le provisionnement initial, sécuriser le compte de console (mot de passe
  fort unique, MFA, compte de secours) et vérifier sa connexion. Un compte déjà
  protégé par MFA peut nécessiter un jeton de maintenance autorisé pour le
  premier provisionnement : le script accepte `AQUAOPS_PROVISION_ADMIN_TOKEN`
  uniquement dans un contexte de maintenance contrôlé. Ne jamais désactiver le
  MFA pour automatiser un déploiement. Ne pas conserver de jeton dans Git.
- `manage-users` est un droit technique large sur le realm aquaops ; les règles
  métier du backend restent nécessaires. Les permissions supplémentaires
  `realm-management` ou les rôles métier sont refusés lors des vérifications.
- La rotation d'un secret compromis est volontaire : elle doit être effectuée
  par le responsable sécurité, puis le provisionneur relancé et Assets redémarré.
  Pour un environnement durci, utiliser un gestionnaire de secrets et TLS.

## Intégration et VM de test

Depuis la racine, `bash deploy/start-integration.sh` migre si nécessaire et lance
le Compose d'intégration avec ses variables existantes. Le service Assets attend
le succès du provisionneur. Le script de déploiement VM `deploy-test.sh` appelle
la même migration avant `up` lorsque l'infrastructure Compose est gérée par ce
projet (`AQUAOPS_WITH_INFRA=true`). Les secrets bootstrap déjà configurés sont
utilisés ; aucun nouveau secret n'est demandé aux collaborateurs.

Pour l'infrastructure Keycloak externe et les manifestes Terraform/Kubernetes,
l'automatisation Compose ne s'applique pas : ne pas présenter cette version
comme qualifiée sur ces environnements. Le contrôleur accepte toujours une
configuration fournie par un gestionnaire de secrets externe. Une migration et
une qualification propres au cluster restent nécessaires avant d'y déployer.

## Recette obligatoire

- Liste réelle, pagination, erreurs explicites lorsque le secret est absent.
- Créer un compte de test avec un mot de passe temporaire unique, vérifier sa présence dans Keycloak et tester la première connexion (changement de mot de passe + configuration OTP). Tester la modification du profil, du rôle, désactivation/réactivation, réinitialisation temporaire et révocation de session. Les comptes créés ont OTP obligatoire à la première connexion ; le flux de connexion existant exige ensuite OTP pour administrateur et superviseur.
- Tester que les rôles superviseur, opérateur et technicien obtiennent 403 sur GET/POST/PUT de l'API utilisateurs ; sans jeton 401. Vérifier que le compte admin existant est en lecture seule dans ce panneau.
- Vérifier le journal d'audit : demande et succès, identité de l'auteur, aucune valeur de mot de passe ou de secret. Les modifications Keycloak et l'audit PostgreSQL ne sont pas atomiques : si une étape échoue, vérifier l'état réel du compte avant une nouvelle tentative.
- Les changements de rôle et désactivations révoquent les sessions, mais les JWT déjà émis peuvent rester acceptés par d'autres services jusqu'à expiration. Prévoir durée courte des jetons et une stratégie de révocation adaptée en production.

## Limites assumées

Les comptes administrateurs existants, comptes de service, comptes appartenant à des groupes ou disposant de rôles directs privilégiés ne peuvent pas être modifiés via le panneau. Les administrateurs peuvent créer/promouvoir un administrateur métier, lequel devient protégé. Pas de suppression définitive de compte. Le panneau indique si CONFIGURE_TOTP est requis, pas si un OTP est déjà enregistré ; il ne réinitialise pas les secrets OTP. Pas de verrou distribué multi-réplicas : les opérations sont sérialisées dans une instance assets-service, et les modifications concurrentes faites via la console restent possibles. Vérifier la configuration de rôles composites et les permissions du compte de service avant production. La rotation du mot de passe de la console et le provisionnement d’un realm durci hors Compose restent des opérations de maintenance sécurité. La persistance H2 est réservée aux environnements de développement/test, pas à la production.

Références : https://www.keycloak.org/docs-api/26.8.0/rest-api/ et https://www.keycloak.org/docs/26.8.0/server_admin/.

## Tests du provisionnement

Tests sans Docker ni secrets réels :

```bash
python3 -B -m unittest discover -s docs/keycloak -p 'test_*.py' -v
```

Test d'intégration réel (Docker et OpenSSL nécessaires, aucun port publié) :

```bash
bash deploy/test/tests/test-keycloak-provision.sh
```

Le test crée un projet Compose jetable unique, valide la création du client,
les droits effectifs, la création d'un utilisateur désactivé, la recréation de
Keycloak et la conservation de l'utilisateur et du secret. Son nettoyage ne
concerne que ce projet de test. Ne jamais remplacer son nom de projet par celui
d'une installation réelle. La CI exécute également ces deux suites.
