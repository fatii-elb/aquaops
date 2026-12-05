# Guide d'intégration dans le dépôt AquaOps (Git Bash, Windows)

Aucune commande ci-dessous ne supprime de données, ne touche aux volumes Docker, au stash ni aux modifications locales existantes. Rien n'est poussé.

## 0. Avant de commencer

```bash
cd /chemin/vers/aquaops-projet
git status --short                  # note les modifications en cours
git stash list                      # le stash existant (angular.json) reste intact
git branch --show-current
```

**FE-3 d'abord.** FE-6 et FE-9 modifient les mêmes fichiers partagés que FE-3. Commite FE-3 sur sa branche (`git add frontend/src` puis `git commit`), fais-la relire et fusionner, puis mets à jour `main` :

```bash
git fetch origin
git switch main && git pull --ff-only origin main
```

Si FE-3 n'est pas encore fusionnée, crée les branches ci-dessous à partir de `feature/FE-3-assets-management` à la place de `origin/main`.

Dézippe l'archive dans un dossier **hors** du dépôt (par exemple `~/Downloads/AquaOps_E3_FE6_BE1_FE9`) et note son chemin : `PKG=~/Downloads/AquaOps_E3_FE6_BE1_FE9`.

## 1. FE-6

```bash
git switch -c feature/FE-6-socle-frontend origin/main        # ou la branche FE-3, voir plus haut
git apply --check "$PKG/FE-6/FE-6.patch" && git apply "$PKG/FE-6/FE-6.patch"
cd frontend && npm ci && npx ng build && npx ng test --watch=false && cd ..
git add frontend/src
git commit -m "FE-6: socle commun frontend"
```

## 2. BE-1 (indépendante : à partir de `main`)

```bash
git switch -c feature/BE-1-api-anomalies origin/main
git apply --check "$PKG/BE-1/BE-1.patch" && git apply "$PKG/BE-1/BE-1.patch"
cd services/detection-service && ./mvnw verify && cd ../..
git add services/detection-service contracts/api/detection.openapi.yaml
git commit -m "BE-1: API de consultation des anomalies (detection-service)"
```

Avant de fusionner : envoyer `BE-1/PROPOSITION-E5-NON-APPLIQUEE/` à E5 et attendre son accord (base `aquaops_detection`, variables d'environnement). Pour tester en local, crée la base sur ton PostgreSQL : `CREATE DATABASE aquaops_detection OWNER aquaops;` (ne pas supprimer de volume).

## 3. FE-9 (au-dessus de FE-6)

```bash
git switch -c feature/FE-9-alertes-anomalies feature/FE-6-socle-frontend
git apply --check "$PKG/FE-9/FE-9.patch" && git apply "$PKG/FE-9/FE-9.patch"
cd frontend && npx ng build && npx ng test --watch=false && cd ..
git add frontend/src
git commit -m "FE-9: page Alertes & Anomalies"
```

Pour une démonstration sans backend : `frontend/src/app/features/anomalies/anomaly-data-source.config.ts` → `mode: 'mock'` (ne pas commiter ce changement).

## 4. En cas de conflit ou d'échec de `git apply --check`

Cela signifie qu'un fichier a changé depuis la base de ce travail (`main` au commit `050737a`). Aucune modification n'a été appliquée. Deux options :
- fichiers **nouveaux** (`fichiers/nouveaux/`) : les copier tels quels, ils ne peuvent pas entrer en conflit ;
- fichiers **modifiés** : appliquer à la main les changements du patch (`git apply --3way` ou lecture de `*.patch`), surtout pour les fichiers de `fichiers/modifies-PARTAGES/` (`app.routes.ts`, `app-shell.ts`, `app-shell.html`), qui sont touchés par d'autres membres. Les versions complètes fournies contiennent les changements de FE-3 et de la tâche ; ne les copie pas par-dessus une version plus récente sans comparer.

## 5. Pull Requests

Une PR par branche (`FE-6`, `BE-1`, `FE-9`), dans cet ordre de fusion : FE-3, FE-6, FE-9 ; BE-1 après l'accord d'E5. Aucun push n'a été fait : `git push -u origin <branche>` quand tu es prêt.

## 6. Contenu de l'archive

- Aucun secret, fichier `.env` réel ni dossier `node_modules`.
- Les fichiers de `fichiers/` sont les versions complètes (pas des extraits).
- `FE-9.patch` s'applique **après** `FE-6.patch` ; `BE-1.patch` s'applique seul sur `main`.
