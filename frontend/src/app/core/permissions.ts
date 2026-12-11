/**
 * Droits d'accès aux pages, par rôle Keycloak. Source unique pour :
 *  - les guards des routes (app.routes.ts), qui bloquent l'accès direct par URL ;
 *  - le menu latéral et les liens / raccourcis des pages, qui masquent ce que le rôle ne peut pas ouvrir.
 * Le backend (SecurityConfig de chaque service) reste seul juge des appels d'API.
 */
export type Role = 'administrateur' | 'superviseur' | 'operateur' | 'technicien';

export const ALL_ROLES: readonly Role[] = ['administrateur', 'superviseur', 'operateur', 'technicien'];

export type PageKey =
  | 'dashboard'
  | 'map'
  | 'incidents'
  | 'alerts'
  | 'notifications'
  | 'assets'
  | 'thresholds'
  | 'rules'
  | 'telemetry'
  | 'interventions'
  | 'reports'
  | 'observability'
  | 'administration'
  | 'audit';

/** null : toute personne connectée (authGuard) ; sinon : l'un des rôles listés (roleGuard). */
export const PAGE_ROLES: Readonly<Record<PageKey, readonly Role[] | null>> = {
  dashboard: ['administrateur', 'superviseur', 'operateur'],
  map: ALL_ROLES,
  incidents: null,
  alerts: null,
  notifications: null,
  assets: ['administrateur'],
  thresholds: ['administrateur'],
  administration: ['administrateur'],
  // Règles : opérateur en lecture seule ; écriture superviseur / administrateur (voir rules-page).
  rules: ['operateur', 'superviseur', 'administrateur'],
  telemetry: ['operateur', 'superviseur', 'administrateur'],
  // Interventions : le technicien ne voit que les siennes (filtré par le serveur).
  interventions: ['technicien', 'superviseur', 'administrateur'],
  reports: ['superviseur', 'administrateur'],
  observability: [],
  audit: ['superviseur', 'administrateur'],
};

/** Changement de statut d'une intervention (PUT /api/assets/interventions/{id}/status). */
export const INTERVENTION_STATUS_ROLES: readonly Role[] = ['technicien', 'superviseur', 'administrateur'];

export type HasAnyRole = (roles: string[]) => boolean;

/** Vrai si l'utilisateur (déjà connecté) peut ouvrir la page : même règle que le guard de la route. */
export function canAccessPage(page: PageKey, hasAnyRole: HasAnyRole): boolean {
  const roles = PAGE_ROLES[page];
  return roles === null || hasAnyRole([...roles]);
}

const ROLE_LABELS: ReadonlyArray<[Role, string]> = [
  ['administrateur', 'Administrateur'],
  ['superviseur', 'Superviseur réseau'],
  ['operateur', 'Opérateur'],
  ['technicien', 'Technicien'],
];

/** Libellé du rôle le plus élevé de l'utilisateur, affiché sous son nom. */
export function roleLabel(hasAnyRole: HasAnyRole): string {
  return ROLE_LABELS.find(([role]) => hasAnyRole([role]))?.[1] ?? 'Utilisateur';
}

/** Le technicien terrain arrive sur ses missions ; les profils mixtes gardent la supervision. */
export function homePath(hasAnyRole: HasAnyRole): string {
  return hasAnyRole(['technicien']) && !hasAnyRole(['administrateur', 'superviseur', 'operateur'])
    ? '/interventions' : '/dashboard';
}

/** Navigation quotidienne : les droits d'accès directs restent définis par PAGE_ROLES. */
export function showInMenu(page: PageKey, hasAnyRole: HasAnyRole): boolean {
  if (!canAccessPage(page, hasAnyRole)) return false;
  if (['alerts', 'thresholds', 'notifications', 'observability'].includes(page)) return false;
  if (homePath(hasAnyRole) === '/interventions') return page === 'interventions' || page === 'map';
  return true;
}
