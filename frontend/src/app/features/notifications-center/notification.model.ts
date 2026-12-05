import { Severity } from '../../shared/badges/badge-labels';

/** Types d'événements d'incident (contrat incident-events.v1) que le service des notifications relaie. */
export type EventType =
  | 'INCIDENT_CREATED'
  | 'INCIDENT_CONFIRMED'
  | 'INCIDENT_ASSIGNED'
  | 'INCIDENT_STATUS_CHANGED'
  | 'INCIDENT_RESOLVED'
  | 'INCIDENT_CLOSED';

/** Catégorie affichée dans le filtre : le type d'événement, ou « autre » pour un message non reconnu. */
export type CategoryKey = EventType | 'OTHER';

export const CATEGORY_LABELS: Record<CategoryKey, string> = {
  INCIDENT_CREATED: 'Nouvel incident',
  INCIDENT_CONFIRMED: 'Confirmation',
  INCIDENT_ASSIGNED: 'Affectation',
  INCIDENT_STATUS_CHANGED: "Changement d'état",
  INCIDENT_RESOLVED: 'Résolution',
  INCIDENT_CLOSED: 'Clôture',
  OTHER: 'Autre',
};

export const CATEGORY_ICONS: Record<CategoryKey, string> = {
  INCIDENT_CREATED: 'emergency',
  INCIDENT_CONFIRMED: 'fact_check',
  INCIDENT_ASSIGNED: 'person_add',
  INCIDENT_STATUS_CHANGED: 'sync',
  INCIDENT_RESOLVED: 'task_alt',
  INCIDENT_CLOSED: 'lock',
  OTHER: 'notifications',
};

/** Criticité : celle de l'incident lié ; « unknown » quand le message ne permet pas de la connaître. */
export type SeverityFilter = Severity | 'unknown';

export interface NotificationItem {
  /** Identifiant stable (empreinte du message + rang parmi les messages identiques) : sert à l'état de lecture. */
  key: string;
  raw: string;
  title: string;
  message: string;
  category: CategoryKey;
  severity: Severity | null;
  /** Date de réception ou d'événement ISO ; nulle quand le service ne la fournit pas. */
  at: string | null;
  zoneId: number | null;
  incidentId: number | null;
  anomalyId: string | null;
  incidentStatus: string | null;
  assignee: string | null;
  read: boolean;
  /** Rang d'arrivée dans la liste du service (départage les messages sans date). */
  index: number;
}

export type ReadTab = 'all' | 'unread' | 'read';
export type Period = 'all' | 'today' | '7d' | '30d';

export interface NotificationFilters {
  query: string;
  tab: ReadTab;
  category: CategoryKey | null;
  severity: SeverityFilter | null;
  zoneId: number | null;
  period: Period;
  order: 'desc' | 'asc';
}

export const NO_FILTERS: NotificationFilters = {
  query: '',
  tab: 'all',
  category: null,
  severity: null,
  zoneId: null,
  period: 'all',
  order: 'desc',
};

export type GroupKey = 'today' | 'yesterday' | 'week' | 'older' | 'undated';

export const GROUP_LABELS: Record<GroupKey, string> = {
  today: "Aujourd'hui",
  yesterday: 'Hier',
  week: 'Cette semaine',
  older: 'Plus anciennes',
  undated: 'Date non fournie par le service',
};

export interface NotificationGroup {
  key: GroupKey;
  label: string;
  items: NotificationItem[];
}
