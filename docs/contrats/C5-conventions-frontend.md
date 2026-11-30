# Contrat C5 - Conventions frontend
# Version 1.0 - 2026-11-30
# Défini par : E6
# Utilisé par : E2, E3, E4

## 1. Garde de rôle (Authentification et autorisation)

- Toute route protégée doit utiliser un `AuthGuard` Angular qui vérifie la présence d'un jeton JWT valide.
- Les rôles autorisés par page sont définis dans le fichier `src/app/core/auth/roles.ts` :
  - `operateur` : accès en lecture (dashboard, incidents).
  - `technicien` : accès en lecture + mise à jour de ses interventions.
  - `superviseur` : accès en lecture + écriture (incidents, seuils).
  - `admin` : accès total (administration, actifs, utilisateurs).
- Si un utilisateur tente d'accéder à une page non autorisée, il est redirigé vers `/acces-refuse` (page dédiée) et l'événement est journalisé.

## 2. Codes d'erreur HTTP et gestion des erreurs

- **401 Unauthorized** : Redirection vers `/login` (session expirée ou jeton invalide).
- **403 Forbidden** : Affichage de la page `/acces-refuse` (droits insuffisants).
- **404 Not Found** : Affichage de la page `/page-introuvable` (ressource inexistante).
- **5xx Server Error** : Affichage d'un bandeau d'erreur global (`<app-error-banner>`) avec un message générique ("Une erreur serveur est survenue. Veuillez réessayer.") et un bouton "Réessayer".

## 3. Composants tableau et filtres

### 3.1 Tableau de données (`<app-data-table>`)
- Colonnes configurables via `@Input() columns: ColumnDef[]`.
- Pagination obligatoire (10, 25, 50 lignes par page).
- Tri par colonne (clic sur l'en-tête).
- État vide : affichage d'un message "Aucune donnée disponible".
- État de chargement : spinner centré.

### 3.2 Filtres (`<app-filter-bar>`)
- Filtres de type : texte (recherche), select (liste déroulante), date (période).
- Les filtres sont synchronisés avec l'URL (`queryParams`) pour permettre le partage de lien.
- Un bouton "Réinitialiser" efface tous les filtres.

## 4. Liste de contrôle pour les nouvelles pages

Avant de soumettre une nouvelle page, vérifier :
- [ ] La page est protégée par le bon `AuthGuard`.
- [ ] Les erreurs 401/403/404/5xx sont gérées (via `HttpErrorInterceptor`).
- [ ] Le tableau utilise `<app-data-table>`.
- [ ] Les filtres utilisent `<app-filter-bar>`.
- [ ] L'état de chargement et l'état vide sont gérés.
- [ ] Les tests unitaires (composant + service) sont écrits.
- [ ] La page est responsive (mobile/desktop).

## 5. Exemple d'implémentation (page Incidents)

```typescript
// app.routes.ts
{
  path: 'incidents',
  component: IncidentsPageComponent,
  canActivate: [AuthGuard],
  data: { roles: ['operateur', 'technicien', 'superviseur', 'admin'] }
}

// incidents-page.component.ts
export class IncidentsPageComponent {
  columns: ColumnDef[] = [
    { key: 'id', label: 'ID', sortable: true },
    { key: 'zone', label: 'Zone', sortable: true },
    { key: 'status', label: 'Statut', sortable: true },
    { key: 'createdAt', label: 'Date', sortable: true }
  ];
}
