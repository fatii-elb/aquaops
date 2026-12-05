# AquaOps · E3 · FE-6, BE-1, FE-9

Livraison des trois tâches du complément du Sprint 4 attribuées à E3. **Lis d'abord la section « Ce qui a été testé » : aucun test Maven ni Angular n'a pu être exécuté dans l'environnement de préparation.**

| Dossier | Tâche | Contenu |
|---|---|---|
| `FE-6/` | Socle commun frontend (3 pts) | composants et utilitaires partagés, pages d'attente, routes, liens de menu |
| `BE-1/` | API de consultation des anomalies (3 pts) | persistance PostgreSQL, `GET /api/detection/anomalies`, sécurité, tests |
| `FE-9/` | Page Alertes & Anomalies (3 pts) | page, fiche détaillée, polling 10 s, compteur dans le menu, tests |

Chaque dossier contient un patch (`*.patch`) et les fichiers complets dans `fichiers/` :
`nouveaux/` (fichiers créés), `modifies/` (fichiers existants modifiés, dans le périmètre de la tâche) et
`modifies-PARTAGES/` (fichiers existants **partagés avec d'autres membres**, à relire avec soin).

## Base de travail et prérequis

- Base : `main` au commit `050737a` (PR #95), **la plus récente que j'ai pu consulter**. Si ton `main` a avancé, relance `git apply --check` : un conflit signalera un fichier partagé modifié entre-temps (voir `GUIDE-INTEGRATION.md`).
- **FE-6 et FE-9 s'appliquent au-dessus de FE-3** (les mêmes lignes de `app.routes.ts` et `app-shell.ts` sont concernées). Ordre : FE-3, FE-6, FE-9.
- BE-1 est indépendante de FE-3 et de FE-6. FE-9 fonctionne sans BE-1 en mode démonstration (`mode: 'mock'`), mais pas en mode `api`.
- **BE-1 ne doit pas être fusionnée avant que E5 ait appliqué la base `aquaops_detection` et les variables d'environnement** (voir `BE-1/PROPOSITION-E5-NON-APPLIQUEE/`). Sans cela, le detection-service ne démarre plus sur la VM (le pipeline déploie à chaque commit sur `main`).

## Hypothèses retenues (à valider avec le PO / E5)

1. **Statut** d'une anomalie : `OPEN` à l'enregistrement, `RESOLVED` au retour à la normale constaté par le moteur (accroche `AnomalyRecoveryListener`). Les contrats Kafka ne changent pas.
2. **Gravité** : déduite du type à la lecture (fuite = CRITICAL, pompe = HIGH, capteur silencieux = MEDIUM, niveau bas = LOW), même table que `PriorityCalculator` (incidents-service), donc dupliquée.
3. **Incident associé** : le frontend croise `GET /api/incidents` par `anomalyId` (aucun couplage entre services).
4. **Noms de zone et de capteur** : résolus par le frontend via `/api/assets/zones` et `/api/assets/sensors`. En cas d'échec, l'écran affiche « Zone N » / « Capteur N ».
5. **Accès** : lecture seule pour les 4 rôles (opérateur, superviseur, technicien, administrateur), comme assets-service. Route `/alerts` : tout utilisateur connecté.
6. **Déduplication** : un même `anomalyId` n'est enregistré qu'une fois, et une seule anomalie ouverte par clé (`TYPE:zone`, ou `SENSOR_SILENT:zone:capteur`). La publication Kafka n'est pas modifiée : seule la conservation est dédupliquée.
7. **Base en mémoire pour les tests (H2, portée test)** : la CI exécute detection sans PostgreSQL ; H2 évite de modifier `ci.yml` (fichier d'E5). Écart avec la convention des autres services : les tests ne valident donc pas les particularités de PostgreSQL.
8. **Politique de panne** : si l'écriture en base échoue, l'anomalie est tout de même publiée sur Kafka (le flux principal ne doit jamais s'arrêter) et l'échec est journalisé.

## FE-6 · Socle commun frontend

Créé (`frontend/src/app/shared/` et `features/placeholder/`) : `http-errors.ts` (messages d'erreur HTTP), `polling.ts` (rafraîchissement périodique, pause quand l'onglet est masqué), `state-block` (chargement, vide, erreur avec « Réessayer »), `pagination`, `badges` (gravité et statut), page d'attente `ComingSoon`.
Fichiers partagés modifiés : `app.routes.ts` (ajout des routes `/telemetry`, `/reports`, `/observability`, protégées par `authGuard`) et `core/layout/app-shell.ts` (liens de ces trois entrées).
Non touchés : pages d'E1, E2, E4, E6, `/interventions`, `dashboard.html`, audit, incidents. Les pages d'attente sont à remplacer par la route de leur responsable.

## BE-1 · API des anomalies (detection-service)

- `GET /api/detection/anomalies` : filtres `zoneId`, `type`, `status` (insensible à la casse), `from`, `to` (date de détection, ISO 8601), `page`, `size` (1 à 200, défaut 20), `sort` (`detectedAt|zoneId|type|status`, `,asc|desc`, défaut `detectedAt,desc`). Réponse `{content, page, size, totalElements, totalPages}`, comme le journal d'audit. 400 pour un paramètre invalide, 401 sans jeton, 403 pour un rôle inconnu.
- Nouveau package `anomaly/` (entité `StoredAnomaly`, dépôt, `AnomalyStore`, contrôleur), `SecurityConfig` et `KeycloakRoleConverter` (copie du modèle d'assets-service), `AnomalyRecoveryListener`.
- Fichiers existants modifiés (service detection uniquement) : `pom.xml`, `application.yml`, `AnomalyPublisher`, `DetectionEngine`, `AnomalyDeduplicator.recover` (renvoie désormais un booléen), `SilenceDetector`, `DetectionConfig`.
- Contrat documenté : `contracts/api/detection.openapi.yaml` (nouveau).
- Passerelle : **aucune modification** ; la route `/api/detection/**` existe déjà. À vérifier à l'exécution (procédure ci-dessous).
- Variables : `DETECTION_DB_URL`, `DB_USER`, `DB_PASSWORD`, `KEYCLOAK_ISSUER_URI` (valeurs par défaut locales, aucun secret dans le code).

## FE-9 · Alertes & Anomalies

- Page `/alerts` (`features/anomalies/`) : liste, date de détection, type, zone, capteur, gravité, statut, incident associé, recherche, filtres (zone, type, statut, période), tri par colonne, pagination, états chargement, vide et erreur, **rafraîchissement automatique toutes les 10 s** (sans chevauchement de requêtes, en pause si l'onglet est masqué), fiche détaillée (délai de détection, durée, incident).
- Source de données : `ApiAnomalyDataSource` (réelle) ou `MockAnomalyDataSource` ; bascule dans `anomaly-data-source.config.ts` (`mode: 'api' | 'mock'`, `refreshMs`).
- Compteur d'anomalies ouvertes : nouvelle entrée `alertsCount` de `AppShell`, affichée sur l'entrée du menu. **Limite** : seule la page Alertes l'alimente. Les autres pages (dont le dashboard, qui a sa propre barre latérale) pourront passer `[alertsCount]` ; je n'ai pas modifié leurs fichiers.
- Limites : la recherche rapide ne porte que sur la page affichée ; le tri par gravité n'est pas proposé (la gravité est calculée, non triable côté serveur) ; `dashboard.html` n'a pas de lien vers `/alerts`.
- Fichiers partagés modifiés : `app.routes.ts`, `app-shell.ts`, `app-shell.html`.

## Ce qui a été testé

**Réellement exécuté dans l'environnement de préparation**

| Vérification | Résultat |
|---|---|
| Syntaxe Java des 20 fichiers de BE-1 (compilateur `javac`) | aucune erreur de syntaxe (la compilation complète est impossible sans les dépendances Spring) |
| Moteur de détection modifié + gravité + déduplicateur, compilés et exécutés avec un journal factice | 8 vérifications sur 8 |
| Règles de FE-9 (`anomaly-rules`) compilées en TypeScript strict, exécutées avec un exécuteur de test maison (pas Vitest) | 17 tests sur 17 |
| Erreurs HTTP de FE-6 (`http-errors`), mêmes conditions | 6 tests sur 6 |
| Équilibre des blocs et balises des gabarits Angular | OK |
| Application des patchs dans l'ordre sur un dépôt neuf | OK (voir `GUIDE-INTEGRATION.md`) |

**Non exécuté : à lancer chez toi**

- Tous les tests Maven de detection (Spring, H2, Kafka embarqué) : 33 nouveaux tests (`SeverityTest` 3, `RecoveryListenerTest` 6, `SilenceRecoveryTest` 2, `AnomalyStoreTests` 8, `AnomalyApiTests` 13, `PersistedAnomalyKafkaIntegrationTest` 1) ainsi que les tests existants, qui passent désormais par la configuration H2.
- `ng build` et tous les tests Angular (environ 50 nouveaux) : composants, pages, polling, routes, menu.
- Aucun test de bout en bout (navigateur, Kafka réel, PostgreSQL réel, passerelle).

Les tests sont écrits d'après les modèles existants du dépôt, mais n'ont jamais tourné : prévois d'éventuels ajustements (imports de test de Spring Boot 4, sélecteurs DOM). Envoie-moi les messages d'erreur et je corrige.

## Commandes de validation (Git Bash, Windows)

```bash
# BE-1 : tests du detection-service
cd services/detection-service
./mvnw verify

# FE-6 et FE-9
cd ../../frontend
npm ci
npx ng build
npx ng test --watch=false
npx prettier --check src/app/shared src/app/features/placeholder src/app/features/anomalies src/app/core/layout
```

## Procédures de test manuel

**FE-6.** Connecté, cliquer sur « Télémétrie & Capteurs », « Rapports & Analyses » et « Observabilité » : une page « Bientôt disponible » s'affiche dans le cadre habituel (menu, barre du haut). Déconnecté, ouvrir `/reports` : retour à la connexion. Vérifier que dashboard, incidents, audit et administration fonctionnent comme avant.

**BE-1.** Prérequis : base `aquaops_detection` créée (`CREATE DATABASE aquaops_detection OWNER aquaops;` sur le PostgreSQL local), Kafka, Keycloak, detection-service et passerelle démarrés.
1. Lancer le simulateur avec le scénario « fuite » (ou envoyer une mesure de pompe en défaut sur `sensor-readings`).
2. Obtenir un jeton Keycloak, puis :
   `curl -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/detection/anomalies?status=OPEN&sort=detectedAt,desc"` : l'anomalie apparaît avec `status: OPEN` et `severity`.
3. Rétablir la mesure normale : la même anomalie passe à `RESOLVED` avec `resolvedAt`.
4. Sans jeton : 401. `?status=ferme` ou `?size=500` : 400. Tester les filtres `zoneId`, `type`, `from`, `to`, `page`, `size`.
5. Vérifier qu'un redémarrage du detection-service ne crée pas de doublon pour une anomalie encore ouverte.

**FE-9.** (Passer `mode` à `'mock'` pour la démonstration sans backend.)
1. Ouvrir `/alerts` : liste, compteur « Anomalies ouvertes », pastille rouge sur l'entrée du menu.
2. Déclencher une fuite : l'anomalie apparaît en moins de 10 s sans recharger la page ; la dernière mise à jour change toutes les 10 s.
3. Filtrer (zone, type, statut, période), trier, paginer, rechercher ; vérifier les paramètres envoyés dans l'onglet Réseau du navigateur.
4. Cliquer sur une ligne : fiche détaillée ; si un incident existe, le lien ouvre `/incidents/{id}`.
5. Arrêter le detection-service : message d'erreur avec « Réessayer » ; le redémarrer, puis cliquer.

## Résumé pour Jira

- **FE-6** : socle partagé (messages d'erreur HTTP, rafraîchissement périodique, bloc d'état, pagination, badges), pages d'attente et routes protégées pour Télémétrie, Rapports et Observabilité, liens de menu. Aucune page d'un autre membre modifiée.
- **BE-1** : les anomalies détectées sont conservées en PostgreSQL (ouverte, puis résolue au retour à la normale, dédupliquées) et exposées par `GET /api/detection/anomalies` (filtres zone, type, statut, période, pagination, tri ; JWT Keycloak, 4 rôles en lecture). Contrat OpenAPI fourni. Dépendance : base `aquaops_detection` et variables d'environnement à appliquer par E5.
- **FE-9** : page « Alertes & Anomalies » (liste filtrable, triable, paginée, fiche détaillée, incident associé, rafraîchissement 10 s, compteur d'anomalies ouvertes dans le menu).

## Titres et descriptions de Pull Request proposés

1. `FE-6 : socle commun frontend (composants partagés, pages d'attente, routes)` : liste des fichiers partagés modifiés (`app.routes.ts`, `app-shell.ts`), pages d'attente à remplacer par leurs responsables.
2. `BE-1 : API de consultation des anomalies (detection-service)` : persistance PostgreSQL, endpoint, sécurité Keycloak, tests. **À fusionner après la mise à jour de l'infrastructure par E5.**
3. `FE-9 : page Alertes & Anomalies` : dépend de FE-6 (et de BE-1 pour le mode `api`).
