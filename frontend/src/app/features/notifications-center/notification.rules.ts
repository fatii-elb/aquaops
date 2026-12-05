import { IncidentStatus } from '../incidents/incident.model';
import { Severity } from '../../shared/badges/badge-labels';
import { NotificationDto } from '../../core/notification-stream';
import { CATEGORY_LABELS, CategoryKey, GROUP_LABELS, GroupKey, NotificationFilters, NotificationGroup, NotificationItem } from './notification.model';

/* ------------------------------------------------------------------ */
/*  Conversion de la réponse du service                                */
/* ------------------------------------------------------------------ */

const SEVERITIES: readonly Severity[] = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];

/** Notification affichable à partir de la réponse du service (liste, détail ou flux temps réel). */
export function toItem(dto: NotificationDto): NotificationItem {
  const category = (dto.type in CATEGORY_LABELS ? dto.type : 'OTHER') as CategoryKey;
  return {
    key: String(dto.id),
    id: dto.id,
    title: dto.title,
    message: dto.message,
    category,
    severity: dto.severity && SEVERITIES.includes(dto.severity) ? dto.severity : null,
    at: dto.occurredAt ?? null,
    zoneId: dto.zoneId ?? null,
    incidentId: dto.incidentId ?? null,
    anomalyId: dto.anomalyId ?? null,
    sensorId: dto.sensorId ?? null,
    incidentStatus: dto.incidentStatus ?? null,
    assignee: dto.assignedTo ?? null,
    actor: dto.actor ?? null,
    read: !!dto.read,
    payload: dto.payload ?? null,
  };
}

const STATUS_LABELS: Record<IncidentStatus, string> = {
  OPEN: 'Ouvert',
  CONFIRMED: 'Confirmé',
  ASSIGNED: 'Affecté',
  IN_PROGRESS: 'En cours',
  RESOLVED: 'Résolu',
  CLOSED: 'Clos',
};

export function incidentStatusLabel(status: string | null): string {
  return status ? (STATUS_LABELS[status as IncidentStatus] ?? status) : '—';
}

/* ------------------------------------------------------------------ */
/*  Filtres -> paramètres de l'API                                     */
/* ------------------------------------------------------------------ */

const DAY = 24 * 60 * 60 * 1000;

export function startOfDay(now: number): number {
  const d = new Date(now);
  d.setHours(0, 0, 0, 0);
  return d.getTime();
}

/** Paramètres de GET /api/notifications pour des filtres, une page et un instant de référence. */
export function toQueryParams(f: NotificationFilters, page: number, size: number, now: number): Record<string, string> {
  const params: Record<string, string> = { page: String(page), size: String(size), sort: `occurredAt,${f.order}` };
  const q = f.query.trim();
  if (q) params['q'] = q.slice(0, 100);
  if (f.tab !== 'all') params['read'] = String(f.tab === 'read');
  if (f.category !== null && f.category !== 'OTHER') params['type'] = f.category;
  if (f.severity !== null) params['severity'] = f.severity === 'unknown' ? 'UNKNOWN' : f.severity;
  if (f.zoneId !== null) params['zoneId'] = String(f.zoneId);
  const since = f.period === 'today' ? startOfDay(now) : f.period === '7d' ? now - 7 * DAY : f.period === '30d' ? now - 30 * DAY : null;
  if (since !== null) params['from'] = new Date(since).toISOString();
  return params;
}

/** Une notification reçue en direct correspond-elle aux filtres affichés ? (pour l'insérer sans recharger) */
export function matchesFilters(item: NotificationItem, f: NotificationFilters, now: number): boolean {
  if (f.tab === 'read' && !item.read) return false;
  if (f.tab === 'unread' && item.read) return false;
  if (f.category !== null && item.category !== f.category) return false;
  if (f.severity !== null && (f.severity === 'unknown' ? item.severity !== null : item.severity !== f.severity)) return false;
  if (f.zoneId !== null && item.zoneId !== f.zoneId) return false;
  const q = normalize(f.query.trim());
  if (q && !normalize(`${item.title} ${item.message}`).includes(q)) return false;
  const params = toQueryParams(f, 0, 1, now);
  if (params['from'] && (item.at === null || Date.parse(item.at) < Date.parse(params['from']))) return false;
  return true;
}

export function normalize(text: string): string {
  return text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
}

export function hasActiveFilters(f: NotificationFilters): boolean {
  return f.query.trim() !== '' || f.tab !== 'all' || f.category !== null || f.severity !== null || f.zoneId !== null || f.period !== 'all';
}

/* ------------------------------------------------------------------ */
/*  Regroupement et horodatage                                         */
/* ------------------------------------------------------------------ */

export function groupKeyOf(at: string | null, now: number): GroupKey {
  if (at === null) {
    return 'undated';
  }
  const t = Date.parse(at);
  if (Number.isNaN(t)) {
    return 'undated';
  }
  const today = startOfDay(now);
  if (t >= today) {
    return 'today';
  }
  if (t >= today - DAY) {
    return 'yesterday';
  }
  if (t >= today - 7 * DAY) {
    return 'week';
  }
  return 'older';
}

/** Regroupe par période en gardant l'ordre reçu du service (déjà trié). */
export function groupByDay(items: NotificationItem[], now: number, order: 'desc' | 'asc' = 'desc'): NotificationGroup[] {
  const order_: GroupKey[] = ['today', 'yesterday', 'week', 'older', 'undated'];
  const groups = order_
    .map((key) => ({ key, label: GROUP_LABELS[key], items: items.filter((i) => groupKeyOf(i.at, now) === key) }))
    .filter((g) => g.items.length > 0);
  return order === 'desc' ? groups : groups.reverse();
}

/** Horodatage relatif : « à l'instant », « il y a 12 min », « il y a 3 h », « hier 16:10 », « 12/11 09:05 ». */
export function relativeTime(at: string | null, now: number): string {
  if (at === null || Number.isNaN(Date.parse(at))) {
    return 'Date inconnue';
  }
  const t = Date.parse(at);
  const seconds = Math.max(0, Math.round((now - t) / 1000));
  if (seconds < 45) {
    return "à l'instant";
  }
  const hhmm = new Date(t).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' });
  const key = groupKeyOf(at, now);
  if (key === 'today') {
    return seconds < 3600 ? `il y a ${Math.max(1, Math.round(seconds / 60))} min` : `il y a ${Math.floor(seconds / 3600)} h`;
  }
  if (key === 'yesterday') {
    return `hier ${hhmm}`;
  }
  const d = new Date(t);
  const p = (n: number) => String(n).padStart(2, '0');
  return `${p(d.getDate())}/${p(d.getMonth() + 1)} ${hhmm}`;
}
