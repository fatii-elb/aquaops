# Regles de detection : API de gestion et moteur

Le service a deux modeles de regles, issus de deux travaux differents :

| | API de gestion (T-05) | Moteur de detection (E1) |
|---|---|---|
| Package | `ruleadmin` | `rules/dynamic` |
| Table | `rule_admin_rule` (+ `rule_admin_version`) | `detection_rule` (+ `detection_rule_version`, `detection_rule_state`) |
| Role | modifier, historiser, restaurer, auditer | evaluer les mesures |
| Lu par le moteur ? | **non** | oui (`DetectionRuleCache`, rechargee toutes les 10 s) |

Sans lien entre les deux, une regle modifiee dans l'ecran des regles n'avait aucun effet sur les alertes.

## Ce qui les relie : `EngineRuleSync`

- Apres chaque ecriture de l'API, la regle est recopiee dans `detection_rule`, **dans la meme transaction**
  (`@TransactionalEventListener(BEFORE_COMMIT)`). Si l'une des deux ecritures echoue, les deux sont annulees.
- Un balayage toutes les 30 s (`detection.rules.sync-ms`) rejoue la recopie et corrige tout ecart. Il est idempotent :
  une regle deja identique n'est pas touchee et sa version ne change pas.
- Le moteur prend la modification en compte au plus tard a son prochain rechargement (10 s). Aucun redemarrage.
- Chaque recopie cree une nouvelle version dans `detection_rule_version` : le moteur remet alors a zero l'etat de la
  regle (attente, cooldown), et `anomalies.rule_version` renvoie a la valeur exacte appliquee.
- Coupe-circuit : `detection.rules.sync.enabled=false` (variable `RULES_SYNC_ENABLED`).

## Correspondance

| Regle d'administration | Regle du moteur |
|---|---|
| `LEAK_PROBABLE` | `LEAK_SUSPECTED` (id `c0a80123-...90ab` pour le modele par defaut) |
| `LOW_LEVEL` | `LOW_LEVEL` (id `...90ac`) |
| `PUMP_FAULT` | `PUMP_FAULT` (id `...90ad`) |
| surcharge de la zone N | regle de portee N, id stable derive du code et de la zone |
| `SENSOR_SILENCE`, types `SILENCE`, `VARIATION`, `BASELINE_DEVIATION` | **non recopies** : le moteur ne sait pas les evaluer (le silence est traite par `SilenceDetector`) |

Les modeles par defaut reprennent l'id des regles amorcees par le moteur : la recopie les **met a jour** au lieu
d'en creer un doublon pour le meme type d'anomalie.

## Limites connues

- **Seules les regles modifiees par une personne sont recopiees** (`updated_by` different de `system`). Les regles creees
  a l'amorcage gardent celles du moteur. Les modeles de l'API sont **alignes** sur la regle que le moteur evalue
  (fenetre de 30 s par condition, pression en `LAST` avec persistance propre a la condition et 2 mesures minimales,
  persistance de la regle nulle pour la fuite) : modifier une valeur dans l'ecran ne change donc rien d'autre dans la
  regle du moteur. Au demarrage, un modele cree par une ancienne version et jamais modifie est realigne (nouvelle
  version, auteur `system`, donc sans recopie). Restaurer une version depuis l'API compte comme une modification.
  `SeedAlignmentTests` compare les deux amorcages et echoue au moindre ecart.
- **Ecart connu** : la persistance du niveau bas vaut 1 s dans l'API et 0 dans le moteur, car la borne de surete
  `rule_bounds` impose au moins 1 s a une regle de seuil. Les surcharges de zone deja creees a l'amorcage par une
  ancienne version gardent leur ancienne forme (elles ne sont pas realignees).
- Une regle hors des bornes du moteur (hysteresis > 50 %, quorum hors 1 a 100, agregat inconnu...) n'est **pas**
  recopiee : `DetectionRuleCache` la refuserait et garderait les anciennes regles pour toutes les zones.
- Les seuils personnalises d'une zone (`ThresholdService`, FR-13) remplacent toujours la valeur de la regle **par defaut**.
  Une regle propre a la zone (surcharge de l'API) n'est plus ecrasee par ces seuils.
- Le modele n'est pas fusionne : deux tables restent. La suite logique est de faire lire et ecrire `detection_rule`
  directement par `RuleAdminService`, puis de supprimer `rule_admin_rule`.
