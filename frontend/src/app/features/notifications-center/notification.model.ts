import { Severity } from '../../shared/badges/badge-labels';

/** Types de notification du service (événements d'incident incident-events.v1 et anomalies anomaly-detected.v1). */
export type EventType =
  | 'INCIDENT_CREATED'
  | 'INCIDENT_CONFIRMED'
  | 'INCIDENT_ASSIGNED'
  | 'INCIDENT_STATUS_CHANGED'
  | 'INCIDENT_RESOLVED'
  | 'INCIDENT_CLOSED'
  | 'ANOMALY_DETECTED'
  | 'MANUAL_MESSAGE'
  | 'INTERVENTION_ASSIGNED';

/** Catégorie affichée : le type de notification, ou « autre » pour un type que cette version ne connaît pas. */
export type CategoryKey = EventType | 'OTHER';

export const CATEGORY_LABELS: Record<CategoryKey, string> = {
  INCIDENT_CREATED: 'Nouvel incident',
  INCIDENT_CONFIRMED: 'Confirmation',
  INCIDENT_ASSIGNED: 'Affectation',
  INCIDENT_STATUS_CHANGED: "Changement d'état",
  INCIDENT_RESOLVED: 'Résolution',
  INCIDENT_CLOSED: 'Clôture',
  ANOMALY_DETECTED: 'Anomalie détectée',
  MANUAL_MESSAGE: 'Message direct',
  INTERVENTION_ASSIGNED: 'Nouvelle mission',
  OTHER: 'Autre',
};

export const CATEGORY_ICONS: Record<CategoryKey, string> = {
  INCIDENT_CREATED: 'emergency',
  INCIDENT_CONFIRMED: 'fact_check',
  INCIDENT_ASSIGNED: 'person_add',
  INCIDENT_STATUS_CHANGED: 'sync',
  INCIDENT_RESOLVED: 'task_alt',
  INCIDENT_CLOSED: 'lock',
  ANOMALY_DETECTED: 'warning',
  MANUAL_MESSAGE: 'mail',
  INTERVENTION_ASSIGNED: 'engineering',
  OTHER: 'notifications',
};

/** Criticité : celle de l'incident lié ; « unknown » quand le message ne permet pas de la connaître. */
export type SeverityFilter = Severity | 'unknown';

export interface NotificationItem {
  /** Identifiant de la notification côté service, en texte (sélection, lien ?n=). */
  key: string;
  id: number;
  title: string;
  message: string;
  category: CategoryKey;
  severity: Severity | null;
  /** Horodatage de l'événement (ISO). */
  at: string | null;
  zoneId: number | null;
  incidentId: number | null;
  anomalyId: string | null;
  sensorId: number | null;
  incidentStatus: string | null;
  assignee: string | null;
  actor: string | null;
  read: boolean;
  /** Événement d'origine (JSON), fourni par le détail. */
  payload: string | null;
}

/** Indicateurs du résumé (GET /api/notifications/summary). */
export interface NotificationCounts {
  total: number;
  unread: number;
  read: number;
  critical: number;
  criticalUnread: number;
  last24h: number;
}

export const EMPTY_COUNTS: NotificationCounts = { total: 0, unread: 0, read: 0, critical: 0, criticalUnread: 0, last24h: 0 };

/** Page renvoyée par GET /api/notifications. */
export interface NotificationPageDto<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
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
  undated: 'Date inconnue',
};

export interface NotificationGroup {
  key: GroupKey;
  label: string;
  items: NotificationItem[];
}
