# Preuve T-15 : page Rapports & Analyses, statistiques du serveur

La page Rapports (indicateurs, graphiques, filtres, export CSV des lignes filtrées, impression, accès réservé au superviseur et à l'administrateur) existait déjà. Cette carte l'enrichit de deux indicateurs fournis par le serveur :

- **Temps moyen de résolution exact** : valeur de `GET /api/incidents/stats` (du signalement au premier passage à « Résolu », d'après l'historique) pour la période choisie. Si le serveur ne répond pas, la page garde l'estimation précédente (dernière mise à jour de l'incident) et l'indique.
- **Anomalies ouvertes en ce moment** : valeur de `GET /api/detection/anomalies/stats`, avec un tiret si le service de détection ne répond pas.

## Tests

Commande : `npx ng test --watch=false --include "src/app/features/reports/**/*.spec.ts"`

Résultat : 3 fichiers de test, 39 tests réussis, 0 échec (dont 4 nouveaux : temps exact du serveur, repli sur l'estimation, nombre d'anomalies ouvertes, tiret si le service ne répond pas). Les tests existants (indicateurs, période, filtres, pagination, CSV, impression) restent verts sans modification.

![Résultat des tests](T-15-tests.png)
