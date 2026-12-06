# T-10 · Dashboard opérationnel dynamique : preuves

- `T-10-dashboard.png` : Dashboard Angular alimenté par `GET /api/dashboard/overview` et `/series`
  (réponses de démonstration servies au navigateur ; aucune donnée en dur dans la page).
- Tests backend : `dashboard-service` 17 tests (couverture 96 %) ; paquets `stats` : incidents 5, détection 3,
  télémétrie 4, sur jeux de données connus (comptes et temps moyen exacts). Suites complètes des services
  modifiés vertes (incidents 165, détection 159, télémétrie 63, passerelle).
- Tests frontend : `dashboard.spec.ts` (chargement, erreur réseau et réessai, source indisponible, état vide,
  filtres qui rechargent tous les widgets, actualisation suspendue quand l'onglet est masqué, erreur de série),
  `zone-cards.spec.ts`, `dashboard-format.spec.ts` ; 401 tests frontend verts.
- `T-10-dashboard-maquette.png` : le même Dashboard remis au style de la maquette d'origine (bandeau d'accueil,
  tuiles avec mini-courbes, schéma du réseau, santé des services, donut des anomalies, activité par jour).
  Toujours alimenté par `/overview` et `/series` (réponses de démonstration servies au navigateur). Les widgets
  de la maquette sans source réelle (météo, qualité de l'eau, Kafka/K3s) ont été remplacés par des données réelles.
