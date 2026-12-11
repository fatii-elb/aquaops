import { canAccessPage } from '../../core/permissions';

const ACTIONS: Record<string, string> = {
  CREATE: 'Création',
  UPDATE: 'Modification',
  DELETE: 'Suppression',
  ASSIGN: 'Affectation',
  STATUS_CHANGE: 'Changement de statut',
  INCIDENT_CREATED: 'Incident créé',
  INCIDENT_CONFIRMED: 'Incident confirmé',
  INCIDENT_ASSIGNED: 'Incident affecté',
  INCIDENT_STATUS_CHANGED: "Statut de l'incident modifié",
  INCIDENT_RESOLVED: 'Incident résolu',
  INCIDENT_CLOSED: 'Incident clos',
  LOGIN: 'Connexion',
  LOGIN_ERROR: 'Échec de connexion',
  LOGOUT: 'Déconnexion',
  RULE_CREATED: 'Règle créée (surcharge de zone)',
  RULE_UPDATED: 'Règle modifiée',
  RULE_ENABLED: 'Règle activée',
  RULE_DISABLED: 'Règle désactivée',
  RULE_RESTORED: 'Règle restaurée',
  RULE_ACCESS_DENIED: 'Accès aux règles refusé',
  USER_CREATE: 'Compte créé', USER_UPDATE: 'Profil modifié', USER_ROLE: 'Rôle modifié',
  USER_ENABLED: 'Statut du compte modifié', USER_PASSWORD: 'Mot de passe temporaire défini',
  USER_MFA: 'Configuration OTP exigée', USER_LOGOUT: 'Sessions révoquées',
  USER_CREATE_REQUEST: 'Création de compte demandée', USER_UPDATE_REQUEST: 'Modification de profil demandée',
  USER_ROLE_REQUEST: 'Changement de rôle demandé', USER_ENABLED_REQUEST: 'Changement de statut demandé',
  USER_PASSWORD_REQUEST: 'Réinitialisation demandée', USER_MFA_REQUEST: 'Configuration OTP demandée',
  USER_LOGOUT_REQUEST: 'Révocation de sessions demandée',
};

const ENTITIES: Record<string, string> = {
  ZONE: 'Zone',
  PIPE: 'Conduite',
  TANK: 'Réservoir',
  PUMP: 'Pompe',
  SENSOR: 'Capteur',
  INTERVENTION: 'Intervention',
  INCIDENT: 'Incident',
  USER: 'Utilisateur',
  RULE: 'Règle de détection',
};

/** Libellé français d'une action ; une valeur inconnue s'affiche telle quelle (jamais d'erreur). */
export function actionLabel(action: string): string {
  return ACTIONS[action] ?? action;
}

export function entityLabel(entityType: string): string {
  return ENTITIES[entityType] ?? entityType;
}

/**
 * Convertit deux jours saisis (AAAA-MM-JJ, heure locale) en instants ISO pour l'API :
 * le jour de début à 00:00:00, le jour de fin à 23:59:59.999, tous deux inclus.
 */
export function periodToIso(from: string, to: string): { from?: string; to?: string } {
  const period: { from?: string; to?: string } = {};
  if (from) period.from = new Date(`${from}T00:00:00`).toISOString();
  if (to) period.to = new Date(`${to}T23:59:59.999`).toISOString();
  return period;
}

/** Message clair pour l'utilisateur à partir d'une erreur HTTP. */
export function errorMessage(error: unknown): string {
  const status =
    typeof error === 'object' && error !== null && 'status' in error ? (error as { status: unknown }).status : undefined;
  switch (status) {
    case 403:
      return "Accès refusé (403) : le journal d'audit est réservé aux rôles superviseur et administrateur.";
    case 401:
      return 'Session expirée : reconnectez-vous.';
    case 400:
      return 'Filtres invalides : vérifiez les dates et la taille de page.';
    case 0:
      return 'Service injoignable : vérifiez la connexion puis réessayez.';
    default:
      return 'Impossible de charger le journal d\u2019audit. Réessayez dans un instant.';
  }
}

/** Destination d'un lien vers l'objet concerné par une ligne du journal. */
export interface EntityLink {
  commands: unknown[];
  queryParams?: Record<string, string>;
}

const ASSET_TYPES = ['ZONE', 'PIPE', 'TANK', 'PUMP', 'SENSOR'];

/**
 * Lien vers la page de l'objet, ou null s'il n'y en a pas ou si le rôle ne peut pas l'ouvrir
 * (les actifs sont réservés à l'administrateur ; un lien vers une page refusée serait trompeur).
 */
export function entityLink(entityType: string, entityId: string | null, hasRole: (roles: string[]) => boolean): EntityLink | null {
  if (!entityId || !/^\d+$/.test(entityId)) return null;
  switch (entityType) {
    case 'INCIDENT':
      return { commands: ['/incidents', entityId] };
    case 'INTERVENTION':
      if (!canAccessPage('interventions', hasRole)) return null;
      return { commands: ['/interventions'], queryParams: { intervention: entityId } };
    case 'RULE':
      if (!canAccessPage('rules', hasRole)) return null;
      return { commands: ['/rules'], queryParams: { rule: entityId } };
    default:
      return ASSET_TYPES.includes(entityType) && canAccessPage('assets', hasRole) ? { commands: ['/assets'] } : null;
  }
}
