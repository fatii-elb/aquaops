# Preuve T-14 : fiche détaillée et statistiques des anomalies

Deux routes en lecture seule s'ajoutent à `GET /api/detection/anomalies` (liste, existante), ouvertes aux quatre rôles :

- `GET /api/detection/anomalies/{id}` : l'anomalie avec la règle qui l'a produite (`ruleId`, `ruleVersion`) et les mesures qui ont justifié la détection (`evidence`). Preuves absentes ou illisibles : objet vide. Identifiant inconnu : 404.
- `GET /api/detection/anomalies/stats` : total, ouvertes, résolues, et répartition des anomalies ouvertes par type et par gravité.

## Tests

Résultat : 25 tests, 0 échec, 0 erreur, `BUILD SUCCESS` (dont 4 nouveaux tests : fiche avec règle, version et preuves ; preuves absentes ou illisibles ; 404 ; statistiques). Les tests existants `AnomalyStoreTests` et `AnomalyApiTests` restent verts.

![Résultat des tests T-14](T-14-tests.png)
