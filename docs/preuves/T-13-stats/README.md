# Preuve T-13 : statistiques des incidents

`GET /api/incidents/stats?from=&to=` renvoie les indicateurs de la page Incidents : total, actifs (OPEN, CONFIRMED, ASSIGNED, IN_PROGRESS), critiques et non assignés (parmi les actifs), résolus (RESOLVED ou CLOSED), temps moyen de résolution en secondes (création jusqu'au premier passage à RESOLVED, nul si aucun), et répartition par statut et par priorité. `from` et `to` (ISO 8601, UTC) filtrent sur la date de création.

## Jeu de référence

6 incidents aux chiffres connus (voir `IncidentStatsTest`) : total 6, actifs 4, critiques 2, non assignés 2, résolus 2, temps moyen 4500 s (7200 s et 1800 s).

## Tests

Résultat : 102 tests, 0 échec, 0 erreur, `BUILD SUCCESS` (dont 4 nouveaux tests de statistiques).

![Résultat des tests des statistiques](T-13-stats-tests.png)
