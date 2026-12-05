# Preuve T-13 : page Incidents, indicateurs et filtres

La page Incidents affiche cinq indicateurs issus de `GET /api/incidents/stats` : actifs, critiques, non affectés, résolus et temps moyen de résolution (tiret tant que les statistiques ne sont pas disponibles). Deux filtres s'ajoutent à la recherche, à la barre de pipeline et aux pastilles de priorité : « Non affectés » et un filtre par zone.

## Tests

Commande : `npx ng test --watch=false --include "src/app/features/incidents/**/*.spec.ts"`

Résultat : 5 fichiers de test, 54 tests réussis, 0 échec (dont 5 nouveaux tests : indicateurs, tiret en cas d'erreur, filtre « Non affectés », filtre de zone, formatage de la durée).

![Résultat des tests de la page Incidents](T-13-front-tests.png)
