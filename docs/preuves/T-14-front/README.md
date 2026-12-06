# Preuve T-14 : page Alertes & Anomalies, fiche et liens

- **Fiche d'une anomalie** : elle affiche la règle qui l'a produite, sa version et les mesures qui ont justifié la détection (`GET /api/detection/anomalies/{id}`). Si le service ne répond pas, la fiche reste utilisable et indique que ces informations sont indisponibles.
- **Adresse `/alerts?anomaly=<id>`** : ouvre directement la fiche de l'anomalie.
- **Panneau d'un incident** : l'identifiant de l'anomalie d'origine devient un lien vers cette fiche. Un incident déclaré à la main n'a pas de lien.
- L'incident associé reste lié depuis la fiche de l'anomalie (déjà en place).

## Tests

Commande : `npx ng test --watch=false --include "src/app/features/anomalies/**/*.spec.ts" --include "src/app/features/incidents/**/*.spec.ts"`

Résultat : 11 fichiers de test, 97 tests réussis, 0 échec (dont 7 nouveaux). Seul changement dans un test existant : `provideRouter([])` ajouté à l'installation de `incident-panel.spec.ts`, car le panneau contient maintenant un lien de routage.

![Résultat des tests](T-14-front-tests.png)
