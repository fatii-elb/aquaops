# notifications-service (owner: E3 depuis le sprint final, T-11 ; auparavant E6)

Port 8085, variable `NOTIFICATIONS_PORT`.

```bash
./mvnw spring-boot:run
curl http://localhost:8085/actuator/health
```

## Centre de notifications (T-11)

Le service consomme `incident-events` et `anomaly-detected` (contrats v1, aucun champ ajouté) et enregistre
chaque notification dans PostgreSQL. L'état de lecture est personnel ; la notification est partagée.

| Table | Rôle |
|---|---|
| `notification` | type, catégorie (INCIDENT, ANOMALY), criticité, titre, message, source, zone, incident, anomalie, capteur, technicien assigné, horodatage, événement d'origine (JSON). Clé de déduplication **unique**. |
| `notification_read` | (notification, utilisateur Keycloak `sub`, date de lecture), unique par couple. |

Les tables sont créées par Hibernate (`ddl-auto=update`, comme le reste du service).

**Déduplication.** Un événement relu dans Kafka a la même clé (`incident:<id>:<type>:<état>:<date>` ou
`anomaly:<anomalyId>`) : il n'est enregistré qu'une fois. Une anomalie persistante republiée avec un nouvel
identifiant (même `dedupKey`) dans la fenêtre `NOTIFICATIONS_DEDUP_WINDOW` (10 min par défaut) ne crée pas de
seconde notification.

**Visibilité (proposition à valider avec le PO).** Opérateur, superviseur et administrateur voient tout. Un
technicien ne voit que les notifications des incidents qui lui sont assignés (le technicien est repris sur les
événements qui suivent l'affectation).

### API (jeton Keycloak obligatoire, sinon 401 ; rôle inconnu : 403)

| Méthode et route | Description |
|---|---|
| `GET /api/notifications` | Liste paginée. Filtres combinables : `q` (titre, message), `type` (répétable), `category`, `severity` (répétable, `UNKNOWN` = non précisée), `read`, `zoneId`, `incidentId`, `from`, `to` (ISO 8601). `page`, `size` (≤ 100), `sort=occurredAt|severity,desc|asc`. |
| `GET /api/notifications/{id}` | Détail, avec l'événement d'origine (`payload`). 404 si invisible pour l'utilisateur. |
| `PUT /api/notifications/{id}/read` | Marquer comme lue (idempotent). |
| `DELETE /api/notifications/{id}/read` | Marquer comme non lue. |
| `POST /api/notifications/read-all` | Tout marquer comme lu ; mêmes filtres facultatifs que la liste. Réponse `{ "updated": n }`. |
| `GET /api/notifications/summary` | `total`, `unread`, `read`, `critical`, `criticalUnread`, `last24h` pour l'utilisateur. |
| `GET /api/notifications/audit` | Journal d'audit (FR-24) : superviseur et administrateur. |
| `GET /api/notifications/list` | Ancienne liste de textes (scripts RC-01, k6) : conservée, jeton désormais obligatoire. |

Contrat complet : `contracts/api/notifications.openapi.yaml`.

### Flux temps réel sécurisé (contrat C4)

`EventSource` ne sait pas envoyer l'en-tête `Authorization`. Le jeton ne doit pas apparaître dans une URL
(journaux du WAF et de la passerelle). Le client procède donc en deux temps :

1. `POST /api/notifications/stream-ticket` avec son jeton : réponse `{ "value": "<ticket>", "expiresAt": "..." }`.
   Ticket aléatoire (256 bits), **à usage unique**, valable `NOTIFICATIONS_STREAM_TICKET_TTL` (30 s).
2. `GET /api/notifications/subscribe?ticket=<ticket>` : flux SSE. Sans ticket valide : 401.

Chaque message porte l'identifiant de la notification (`id:`) et la notification en JSON (`data:`), sans nom
d'événement. Reprise : en-tête `Last-Event-ID` (reconnexion du navigateur) ou paramètre `lastEventId` (le
client rouvre le flux avec un nouveau ticket) : les 100 notifications manquées au plus sont renvoyées d'abord.
Un commentaire `:keepalive` part toutes les 20 s (`NOTIFICATIONS_HEARTBEAT_MS`) ; le flux se ferme après 30 min
(`NOTIFICATIONS_STREAM_TIMEOUT_MS`) et le client le rouvre.

Pour le WAF et la passerelle (E5) : le chemin reste `/api/notifications/subscribe` (déjà sans mise en tampon
dans le nginx du frontend) ; il faut un délai de lecture supérieur à 20 s et ne pas journaliser la chaîne de
requête si possible (le ticket est de toute façon déjà consommé).

Limite : les tickets et les clients connectés sont gardés en mémoire ; le service doit tourner en un seul
exemplaire (c'est le cas aujourd'hui), sinon un ticket émis par une instance n'est pas reconnu par une autre.

### Variables d'environnement

| Variable | Défaut |
|---|---|
| `KEYCLOAK_ISSUER_URI` | `http://localhost:8180/realms/aquaops` |
| `NOTIFICATIONS_DB_URL` | `jdbc:postgresql://localhost:5432/aquaops_notifications` |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` |
| `NOTIFICATIONS_ANOMALY_TOPIC` | `anomaly-detected` |
| `NOTIFICATIONS_DEDUP_WINDOW` | `PT10M` |
| `NOTIFICATIONS_STREAM_TICKET_TTL` | `PT30S` |
| `NOTIFICATIONS_STREAM_TIMEOUT_MS` | `1800000` |
| `NOTIFICATIONS_HEARTBEAT_MS` | `20000` |

### E-mail des incidents critiques (FR-22)

Envoyé à la création d'un incident de priorité `CRITICAL` (champ `priority` du contrat v1 ; `severity` accepté),
une seule fois même si l'événement est relu.
