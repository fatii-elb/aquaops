# dashboard-service (propriétaire : E3, carte T-10)

Service **en lecture seule** qui alimente le Dashboard Angular. Port **8087** ; derrière la passerelle,
toutes les routes commencent par `/api/dashboard/`. Aucune base de données, aucun Kafka.

## Décision d'architecture (T-10, sous-tâche 1)

| Option | Retenue | Raison |
|---|---|---|
| **A. Appels aux API des services + paquets `stats` en lecture seule** | ✅ | Plan du sprint final : réutiliser les API existantes ; une base par service est respectée ; chaque statistique est calculée là où sont les données. |
| B. Lecture SQL directe des bases des autres services | ❌ | Couplage aux schémas des autres membres : un changement de table casserait le Dashboard sans que leurs tests le voient. |

Conséquences :

- `dashboard-service` appelle **en parallèle** (fils virtuels) les actifs, les incidents, la détection et la
  télémétrie, avec un délai de connexion de 2 s et de lecture de 5 s (`DASHBOARD_CONNECT_TIMEOUT_MS`, `DASHBOARD_READ_TIMEOUT_MS`).
- Le **jeton de l'utilisateur** est transmis à chaque appel : les services qui vérifient les rôles
  (actifs, détection) appliquent leurs propres droits.
- Les statistiques qui n'existaient pas sont ajoutées dans un paquet isolé **`stats`** (lecture seule) de chaque
  service, relu par son propriétaire. Les agrégats sont calculés **par la base** (GROUP BY, AVG, `date_bin`).
- **Une source en panne n'empêche pas l'affichage des autres** : ses valeurs sont `null` (jamais 0) et
  `sources.<nom>.status = "DOWN"`. Si toutes les sources sont en panne : **502**.
- Avec `EUREKA_ENABLED=true`, le service s'inscrit dans Eureka et joint les autres par leur nom Eureka
  (`http://incidents-service`, répartition de charge) ; sinon par les adresses fixes `DASHBOARD_*_URL`.

### Paquets `stats` ajoutés dans les autres services

| Service (propriétaire) | Route | Contenu |
|---|---|---|
| incidents-service (E4) | `GET /api/incidents/stats/dashboard?zoneId&type&priority&from&to` | ouverts, critiques, non affectés, résolus, temps moyen de résolution, par état, priorité, zone, jour, 5 plus récents |
| detection-service (E1/E4) | `GET /api/detection/anomalies/stats/dashboard?zoneId&type&severity&from&to` | ouvertes, résolues, par type, gravité, état, zone, jour, capteurs silencieux (anomalie `SENSOR_SILENT` ouverte) |
| telemetry-service (E1) | `GET /api/telemetry/stats/latest?zoneId` | dernière mesure de chaque capteur (parcours d'index, sans lire toute la table) |
| telemetry-service (E1) | `GET /api/telemetry/stats/series?type&zoneId&sensorId&from&to&points` | série agrégée par la base (`date_bin`) : moyenne, min, max, nombre ; au plus `points` (≤ 500) points, 31 jours au plus |

Les chemins sont distincts de `GET /api/incidents/stats` (T-13) et `GET /api/detection/anomalies/stats` (T-14) d'E4.
telemetry-service reçoit aussi l'index `idx_readings_type_time (type, measured_at)` pour la série.

**Deux familles de compteurs** : « état courant » (ouverts, critiques, non affectés : quelle que soit la période)
et « sur la période » (total, résolus, répartitions, par jour, temps moyen : créés/détectés entre `from` et `to`).
Les filtres zone, type et criticité s'appliquent partout.

## API

Jeton Keycloak obligatoire (401 sinon) ; lecture pour `operateur`, `superviseur`, `technicien`, `administrateur`
(403 pour un autre rôle) ; toute écriture est refusée. Dates ISO 8601 UTC ; période par défaut : 24 dernières
heures, 31 jours au plus (400 au-delà).

| Route | Paramètres | Réponse |
|---|---|---|
| `GET /api/dashboard/overview` | `zoneId`, `type` (ex. `LEAK_SUSPECTED`), `severity` (`LOW`…`CRITICAL`), `from`, `to` | KPI, statistiques, état des zones, état des sources |
| `GET /api/dashboard/sensors` | `zoneId` | état (`ACTIF`, `SILENCIEUX`, `INCONNU`) et dernière mesure de chaque capteur |
| `GET /api/dashboard/series` | `type` (`PRESSURE`, `FLOW`, `LEVEL`), `zoneId`, `sensorId`, `from`, `to`, `points` (1–500, 120 par défaut) | série agrégée |
| `GET /api/dashboard/weather` | aucun | météo actuelle de la ville (Open-Meteo, sans clé) : température, code WMO, libellé, vent ; cache 10 min, dernière valeur connue (`stale: true`) si Open-Meteo ne répond plus, 503 sinon |

### Exemple : `GET /api/dashboard/overview?zoneId=3&from=2026-12-04T12:00:00Z&to=2026-12-05T12:00:00Z`

```json
{
  "generatedAt": "2026-12-05T12:00:00Z",
  "filters": { "zoneId": 3, "type": null, "severity": null,
               "from": "2026-12-04T12:00:00Z", "to": "2026-12-05T12:00:00Z" },
  "kpis": {
    "openIncidents": 2, "criticalIncidents": 1, "unassignedIncidents": 1,
    "meanResolutionSeconds": 3600, "openAnomalies": 3,
    "activeSensors": 3, "silentSensors": 1, "totalSensors": 4,
    "zonesByState": { "NORMAL": 0, "ALERTE": 0, "CRITIQUE": 1 }
  },
  "incidents": {
    "total": 4, "resolved": 2,
    "byStatus": { "OPEN": 1, "CONFIRMED": 0, "ASSIGNED": 1, "IN_PROGRESS": 0, "RESOLVED": 1, "CLOSED": 1 },
    "byPriority": { "LOW": 1, "MEDIUM": 0, "HIGH": 1, "CRITICAL": 2 },
    "byDay": [ { "day": "2026-12-04", "count": 2 }, { "day": "2026-12-05", "count": 2 } ],
    "recent": [ { "id": 42, "zoneId": 3, "sensorId": "7", "type": "LEAK_SUSPECTED", "priority": "CRITICAL",
                  "status": "OPEN", "assignee": null, "createdAt": "2026-12-05T11:50:00Z" } ]
  },
  "anomalies": {
    "total": 4, "resolved": 2,
    "byType": { "LEAK_SUSPECTED": 1, "LOW_LEVEL": 1, "PUMP_FAULT": 1, "SENSOR_SILENT": 1 },
    "bySeverity": { "LOW": 1, "MEDIUM": 1, "HIGH": 1, "CRITICAL": 1 },
    "byDay": [ { "day": "2026-12-05", "count": 4 } ]
  },
  "zones": [ {
    "id": 3, "name": "Souissi", "state": "CRITIQUE",
    "openIncidents": 2, "criticalIncidents": 1, "openAnomalies": 3,
    "sensorsTotal": 4, "sensorsActive": 3, "sensorsSilent": 1,
    "pressureBar": 1.4, "flowM3h": 48.1, "levelM": null, "pumpState": null,
    "updatedAt": "2026-12-05T11:59:58Z"
  } ],
  "sources": { "assets": { "status": "UP", "message": null }, "incidents": { "status": "UP", "message": null },
               "detection": { "status": "UP", "message": null }, "telemetry": { "status": "UP", "message": null } }
}
```

Source en panne (ex. incidents) : `"kpis.openIncidents": null`, `"incidents": null`,
`"sources.incidents": { "status": "DOWN", "message": "indisponible" }`.

### Exemple : `GET /api/dashboard/series?type=PRESSURE&zoneId=3&points=2&from=2026-12-05T10:00:00Z&to=2026-12-05T10:02:00Z`

```json
{ "type": "PRESSURE", "zoneId": 3, "sensorId": null,
  "from": "2026-12-05T10:00:00Z", "to": "2026-12-05T10:02:00Z", "stepSeconds": 60,
  "points": [ { "t": "2026-12-05T10:00:00Z", "avg": 2.0, "min": 1.0, "max": 3.0, "count": 3 },
              { "t": "2026-12-05T10:01:00Z", "avg": 4.0, "min": 4.0, "max": 4.0, "count": 1 } ] }
```

### Règles de calcul

- **Zone** : `CRITIQUE` si un incident `CRITICAL` ou une anomalie `CRITICAL`/`HIGH` est ouvert ; `ALERTE` si un autre
  incident ou anomalie est ouvert, ou si un capteur est silencieux ; `NORMAL` sinon ; `INCONNU` si incidents et
  détection sont tous deux en panne. Valeurs : dernière mesure, cas le plus défavorable (pression et niveau les plus
  bas, débit le plus haut, pompe en défaut si l'une l'est).
- **Capteur silencieux** : aucune mesure depuis `DASHBOARD_SILENCE_SECONDS` (60 s), aucune mesure du tout, ou anomalie
  `SENSOR_SILENT` ouverte.
- **Temps moyen de résolution** : de la création au **premier** passage à `RESOLVED` (historique), incidents créés sur la période.

## Variables d'environnement

| Variable | Défaut | Rôle |
|---|---|---|
| `DASHBOARD_PORT` | 8087 | port |
| `KEYCLOAK_ISSUER_URI` | `http://localhost:8180/realms/aquaops` | émetteur des jetons |
| `EUREKA_ENABLED`, `EUREKA_URL` | `false`, `http://localhost:8761/eureka` | inscription et résolution par Eureka |
| `DASHBOARD_INCIDENTS_URL` … `DASHBOARD_ASSETS_URL` | `http://localhost:808x` | services lus (avec Eureka : `http://<nom>-service`) |
| `DASHBOARD_SILENCE_SECONDS` | 60 | seuil de silence d'un capteur |
| `SHUTDOWN_TIMEOUT` | 20s | arrêt gracieux |

## Lancer et tester

```bash
cd services/dashboard-service
sh ./mvnw spring-boot:run      # nécessite les autres services (ou des sources en panne : réponse partielle)
sh ./mvnw verify               # 17 tests, sans base ni réseau ; couverture JaCoCo ≥ 70 %
```

Tests : `OverviewAssemblerTests` (KPI et états exacts sur un jeu de données connu, pannes partielles),
`DownstreamClientTests` (chemins, paramètres et jeton transmis), `DashboardApiTests` (401/403, filtres invalides 400,
période par défaut, panne partielle, panne totale 502).
Les paquets `stats` ont leurs tests dans chaque service (`IncidentStatsRepositoryTests`, `AnomalyStatsTests`,
`ReadingStatsTests`), sur des jeux de données connus.

Déploiement : image `dashboard` (Dockerfile commun `deploy/docker/spring-service.Dockerfile`, job `publish.yml`),
manifestes `deploy/k8s/dashboard-service` (`kubectl apply -k`), route passerelle `/api/dashboard/**`.
