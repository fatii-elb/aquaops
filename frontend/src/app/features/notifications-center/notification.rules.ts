import { Incident, IncidentStatus } from '../incidents/incident.model';
import { typeLabel } from '../anomalies/anomaly.model';
import { Severity } from '../../shared/badges/badge-labels';
import {
  CATEGORY_LABELS,
  CategoryKey,
  EventType,
  GROUP_LABELS,
  GroupKey,
  NotificationFilters,
  NotificationGroup,
  NotificationItem,
} from './notification.model';

/* ------------------------------------------------------------------ */
/*  Identité et fusion des messages                                    */
/* ------------------------------------------------------------------ */

/** Empreinte courte et stable d'un texte (identifiant de notification, pas une fonction de sécurité). */
export function hashText(text: string): string {
  let h = 5381;
  for (let i = 0; i < text.length; i++) {
    h = ((h << 5) + h + text.charCodeAt(i)) | 0;
  }
  return (h >>> 0).toString(16);
}

/** Message reçu en direct pendant la session. */
export interface LiveMessage {
  raw: string;
  receivedAt: string;
}

export interface MergedMessage {
  key: string;
  raw: string;
  /** Date de réception connue (messages vus en direct) ; nulle pour l'historique du service. */
  at: string | null;
  index: number;
}

/**
 * Fusionne l'historique du service (liste de textes, du plus ancien au plus récent, sans date) et les messages
 * reçus en direct. Un message vu en direct reçoit sa date ; les autres restent sans date : on n'en invente aucune.
 * L'identifiant d'un message est son empreinte et son rang parmi les messages identiques, stable d'une actualisation à l'autre.
 */
export function mergeMessages(history: string[], live: LiveMessage[]): MergedMessage[] {
  const times: Array<string | null> = history.map(() => null);
  const matched = new Set<number>();
  const extras: LiveMessage[] = [];

  // Du plus récent au plus ancien : un message direct correspond au dernier message identique non encore attribué.
  for (let i = live.length - 1; i >= 0; i--) {
    let found = -1;
    for (let j = history.length - 1; j >= 0; j--) {
      if (!matched.has(j) && history[j] === live[i].raw) {
        found = j;
        break;
      }
    }
    if (found >= 0) {
      matched.add(found);
      times[found] = live[i].receivedAt;
    } else {
      extras.unshift(live[i]);
    }
  }

  const all = [
    ...history.map((raw, i) => ({ raw, at: times[i] })),
    ...extras.map((m) => ({ raw: m.raw, at: m.receivedAt as string | null })),
  ];
  const seen = new Map<string, number>();
  return all.map((m, index) => {
    const hash = hashText(m.raw);
    const n = (seen.get(hash) ?? 0) + 1;
    seen.set(hash, n);
    return { key: `${hash}#${n}`, raw: m.raw, at: m.at, index };
  });
}

/* ------------------------------------------------------------------ */
/*  Lecture d'un message                                               */
/* ------------------------------------------------------------------ */

export interface ParsedMessage {
  eventType: EventType | null;
  incidentId: number | null;
  zoneId: number | null;
  priority: Severity | null;
  anomalyId: string | null;
  status: string | null;
  assignee: string | null;
  occurredAt: string | null;
}

const EVENT_TYPES: readonly EventType[] = [
  'INCIDENT_CREATED',
  'INCIDENT_CONFIRMED',
  'INCIDENT_ASSIGNED',
  'INCIDENT_STATUS_CHANGED',
  'INCIDENT_RESOLVED',
  'INCIDENT_CLOSED',
];
const PRIORITIES: readonly string[] = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];

const EMPTY: ParsedMessage = { eventType: null, incidentId: null, zoneId: null, priority: null, anomalyId: null, status: null, assignee: null, occurredAt: null };

function asInt(v: unknown): number | null {
  const n = typeof v === 'string' ? Number(v) : v;
  return typeof n === 'number' && Number.isInteger(n) && n >= 0 ? n : null;
}

function asString(v: unknown): string | null {
  return typeof v === 'string' && v.trim() !== '' ? v : null;
}

/**
 * Extrait ce qu'on sait d'un message : le texte « Événement: TYPE - Incident N (Zone Z) » envoyé aujourd'hui par
 * le service, ou un JSON conforme à incident-events.v1 (futur service enrichi). Un message inconnu reste lisible tel quel.
 */
export function parseMessage(raw: string): ParsedMessage {
  const text = raw.trim();
  if (text.startsWith('{')) {
    try {
      const o = JSON.parse(text) as Record<string, unknown>;
      const type = asString(o['eventType']) as EventType | null;
      const priority = asString(o['priority']);
      return {
        eventType: type && EVENT_TYPES.includes(type) ? type : null,
        incidentId: asInt(o['incidentId']),
        zoneId: asInt(o['zoneId']),
        priority: priority && PRIORITIES.includes(priority) ? (priority as Severity) : null,
        anomalyId: asString(o['anomalyId']),
        status: asString(o['status']) ?? asString(o['newStatus']),
        assignee: asString(o['assignedTo']) ?? asString(o['assignee']),
        occurredAt: asString(o['occurredAt']) ?? asString(o['timestamp']),
      };
    } catch {
      return { ...EMPTY };
    }
  }
  const type = /\b(INCIDENT_[A-Z_]+)\b/.exec(text)?.[1] as EventType | undefined;
  const incident = /incident\s*#?\s*(\d+)/i.exec(text)?.[1];
  const zone = /zone\s*#?\s*(\d+)/i.exec(text)?.[1];
  return {
    ...EMPTY,
    eventType: type && EVENT_TYPES.includes(type) ? type : null,
    incidentId: incident ? Number(incident) : null,
    zoneId: zone ? Number(zone) : null,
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

function sentence(category: CategoryKey, assignee: string | null, status: string | null): string {
  switch (category) {
    case 'INCIDENT_CREATED':
      return 'Un nouvel incident a été créé.';
    case 'INCIDENT_CONFIRMED':
      return "L'incident a été confirmé.";
    case 'INCIDENT_ASSIGNED':
      return assignee ? `L'incident a été affecté à ${assignee}.` : "L'incident a été affecté.";
    case 'INCIDENT_STATUS_CHANGED':
      return status ? `L'incident est passé au statut « ${incidentStatusLabel(status)} ».` : "Le statut de l'incident a changé.";
    case 'INCIDENT_RESOLVED':
      return "L'incident a été résolu.";
    case 'INCIDENT_CLOSED':
      return "L'incident a été clos.";
    default:
      return '';
  }
}

/** Notification affichable : le message du service, complété par l'incident lié quand il est connu (criticité, zone, anomalie). */
export function toItem(entry: MergedMessage, incidents: ReadonlyMap<number, Incident>, read: ReadonlySet<string>): NotificationItem {
  const parsed = parseMessage(entry.raw);
  const incident = parsed.incidentId !== null ? incidents.get(parsed.incidentId) : undefined;
  const category: CategoryKey = parsed.eventType ?? 'OTHER';
  const assignee = incident?.assignee ?? parsed.assignee;
  const status = incident?.status ?? parsed.status;

  const title =
    parsed.incidentId !== null && category !== 'OTHER'
      ? `Incident n° ${parsed.incidentId} · ${CATEGORY_LABELS[category]}`
      : entry.raw.length > 80
        ? `${entry.raw.slice(0, 77)}…`
        : entry.raw;

  const parts = category === 'OTHER' ? [entry.raw] : [sentence(category, assignee, status)];
  if (incident?.type) {
    parts.push(`Type d'anomalie : ${typeLabel(incident.type)}.`);
  }
  if (incident?.description) {
    parts.push(incident.description);
  }

  return {
    key: entry.key,
    raw: entry.raw,
    title,
    message: parts.join(' '),
    category,
    severity: incident?.priority ?? parsed.priority,
    at: entry.at ?? parsed.occurredAt,
    zoneId: incident?.zoneId ?? parsed.zoneId,
    incidentId: parsed.incidentId,
    anomalyId: incident?.anomalyId ?? parsed.anomalyId,
    incidentStatus: status,
    assignee,
    read: read.has(entry.key),
    index: entry.index,
  };
}

/* ------------------------------------------------------------------ */
/*  Compteurs, filtres, tri, regroupement                              */
/* ------------------------------------------------------------------ */

export interface Counts {
  total: number;
  unread: number;
  read: number;
  critical: number;
}

export function countItems(items: NotificationItem[]): Counts {
  const unread = items.filter((i) => !i.read).length;
  return {
    total: items.length,
    unread,
    read: items.length - unread,
    critical: items.filter((i) => i.severity === 'CRITICAL').length,
  };
}

export function normalize(text: string): string {
  return text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
}

export function startOfDay(now: number): number {
  const d = new Date(now);
  d.setHours(0, 0, 0, 0);
  return d.getTime();
}

const DAY = 24 * 60 * 60 * 1000;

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

/** Plus récentes d'abord (ou l'inverse). Un message sans date est considéré comme plus ancien que tout message daté. */
export function sortItems(items: NotificationItem[], order: 'desc' | 'asc'): NotificationItem[] {
  const factor = order === 'desc' ? -1 : 1;
  const time = (i: NotificationItem) => (i.at === null || Number.isNaN(Date.parse(i.at)) ? null : Date.parse(i.at));
  return [...items].sort((a, b) => {
    const x = time(a);
    const y = time(b);
    if (x !== null && y !== null && x !== y) {
      return (x - y) * factor;
    }
    if (x === null && y !== null) {
      return -1 * factor;
    }
    if (x !== null && y === null) {
      return 1 * factor;
    }
    return (a.index - b.index) * factor;
  });
}

export function applyFilters(items: NotificationItem[], f: NotificationFilters, now: number, zoneName: (id: number) => string): NotificationItem[] {
  const q = normalize(f.query.trim());
  const today = startOfDay(now);
  const since = f.period === 'today' ? today : f.period === '7d' ? now - 7 * DAY : f.period === '30d' ? now - 30 * DAY : null;

  const kept = items.filter((i) => {
    if (f.tab === 'unread' && i.read) {
      return false;
    }
    if (f.tab === 'read' && !i.read) {
      return false;
    }
    if (f.category !== null && i.category !== f.category) {
      return false;
    }
    if (f.severity !== null && (f.severity === 'unknown' ? i.severity !== null : i.severity !== f.severity)) {
      return false;
    }
    if (f.zoneId !== null && i.zoneId !== f.zoneId) {
      return false;
    }
    if (since !== null) {
      const t = i.at === null ? NaN : Date.parse(i.at);
      if (Number.isNaN(t) || t < since) {
        return false;
      }
    }
    if (q !== '') {
      const hay = normalize(
        [i.title, i.message, CATEGORY_LABELS[i.category], i.zoneId !== null ? zoneName(i.zoneId) : '', i.incidentId ?? '', i.anomalyId ?? '', i.assignee ?? ''].join(' '),
      );
      if (!hay.includes(q)) {
        return false;
      }
    }
    return true;
  });
  return sortItems(kept, f.order);
}

export function groupByDay(items: NotificationItem[], now: number, order: 'desc' | 'asc' = 'desc'): NotificationGroup[] {
  const order_: GroupKey[] = ['today', 'yesterday', 'week', 'older', 'undated'];
  const groups = order_
    .map((key) => ({ key, label: GROUP_LABELS[key], items: items.filter((i) => groupKeyOf(i.at, now) === key) }))
    .filter((g) => g.items.length > 0);
  return order === 'desc' ? groups : groups.reverse();
}

export function hasActiveFilters(f: NotificationFilters): boolean {
  return f.query.trim() !== '' || f.tab !== 'all' || f.category !== null || f.severity !== null || f.zoneId !== null || f.period !== 'all';
}

export function paginateItems<T>(items: T[], page: number, size: number): { items: T[]; page: number; total: number } {
  const last = Math.max(0, Math.ceil(items.length / size) - 1);
  const current = Math.min(Math.max(0, page), last);
  return { items: items.slice(current * size, current * size + size), page: current, total: items.length };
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
