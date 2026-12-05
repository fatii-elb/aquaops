import { describe, expect, it } from 'vitest';
import { Incident } from '../incidents/incident.model';
import { INCIDENTS, RAW } from './notification.fixtures';
import { NO_FILTERS, NotificationFilters, NotificationItem } from './notification.model';
import {
  applyFilters,
  countItems,
  groupByDay,
  hashText,
  hasActiveFilters,
  mergeMessages,
  paginateItems,
  parseMessage,
  relativeTime,
  sortItems,
  toItem,
} from './notification.rules';

const NOW = Date.parse('2026-11-25T12:00:00');
const iso = (offsetMs: number) => new Date(NOW + offsetMs).toISOString();
const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const incidents = new Map<number, Incident>(INCIDENTS.map((i) => [i.id, i]));
const zoneName = (id: number) => (id === 3 ? 'Zone Est' : `Zone ${id}`);

function item(over: Partial<NotificationItem>): NotificationItem {
  return { key: 'k', raw: 'r', title: 'Titre', message: 'Message', category: 'INCIDENT_CREATED', severity: null, at: null, zoneId: null, incidentId: null,
    anomalyId: null, incidentStatus: null, assignee: null, read: false, index: 0, ...over };
}
const f = (patch: Partial<NotificationFilters>): NotificationFilters => ({ ...NO_FILTERS, ...patch });

describe('mergeMessages', () => {
  it('sans message direct : l’historique du service, sans date inventée', () => {
    const merged = mergeMessages([RAW.created42, RAW.assigned41], []);
    expect(merged.map((m) => m.at)).toEqual([null, null]);
    expect(merged.map((m) => m.index)).toEqual([0, 1]);
  });

  it('un message vu en direct reçoit sa date de réception', () => {
    const merged = mergeMessages([RAW.created42, RAW.assigned41], [{ raw: RAW.assigned41, receivedAt: '2026-11-25T11:00:00Z' }]);
    expect(merged[0].at).toBeNull();
    expect(merged[1].at).toBe('2026-11-25T11:00:00Z');
  });

  it('un message direct absent de l’historique est ajouté à la fin', () => {
    const merged = mergeMessages([RAW.created42], [{ raw: RAW.closed37, receivedAt: '2026-11-25T11:00:00Z' }]);
    expect(merged.map((m) => m.raw)).toEqual([RAW.created42, RAW.closed37]);
    expect(merged[1].at).toBe('2026-11-25T11:00:00Z');
  });

  it('deux messages identiques : le plus récent prend la date la plus récente, pas de doublon', () => {
    const live = [{ raw: RAW.created42, receivedAt: 'T1' }, { raw: RAW.created42, receivedAt: 'T2' }];
    const merged = mergeMessages([RAW.created42, RAW.created42], live);
    expect(merged).toHaveLength(2);
    expect(merged.map((m) => m.at)).toEqual(['T1', 'T2']);
  });

  it('les identifiants sont stables d’une actualisation à l’autre et distincts pour des messages identiques', () => {
    const a = mergeMessages([RAW.created42, RAW.created42], []);
    const b = mergeMessages([RAW.created42, RAW.created42, RAW.closed37], []);
    expect(a[0].key).not.toBe(a[1].key);
    expect(b[0].key).toBe(a[0].key);
    expect(b[1].key).toBe(a[1].key);
    expect(a[0].key.startsWith(hashText(RAW.created42))).toBe(true);
  });

  it('liste vide', () => {
    expect(mergeMessages([], [])).toEqual([]);
  });
});

describe('parseMessage', () => {
  it('lit le texte envoyé aujourd’hui par le service', () => {
    expect(parseMessage(RAW.created42)).toMatchObject({ eventType: 'INCIDENT_CREATED', incidentId: 42, zoneId: 3 });
  });

  it('lit un JSON conforme à incident-events.v1 (service enrichi)', () => {
    const json = JSON.stringify({ eventType: 'INCIDENT_ASSIGNED', incidentId: 7, zoneId: 2, priority: 'HIGH', anomalyId: 'a-7', assignedTo: 'tech', occurredAt: '2026-11-25T10:00:00Z' });
    expect(parseMessage(json)).toEqual({ eventType: 'INCIDENT_ASSIGNED', incidentId: 7, zoneId: 2, priority: 'HIGH', anomalyId: 'a-7', status: null, assignee: 'tech', occurredAt: '2026-11-25T10:00:00Z' });
  });

  it('un message inconnu ou un JSON invalide ne plante pas', () => {
    expect(parseMessage(RAW.unknown).eventType).toBeNull();
    expect(parseMessage('{pas du json').incidentId).toBeNull();
    expect(parseMessage(JSON.stringify({ eventType: 'AUTRE', priority: 'BIZARRE', incidentId: -3 }))).toMatchObject({ eventType: null, priority: null, incidentId: null });
  });
});

describe('toItem', () => {
  const entry = (raw: string, key = 'k1') => ({ key, raw, at: null, index: 0 });

  it('complète le message avec l’incident lié : criticité, zone, anomalie, type', () => {
    const n = toItem(entry(RAW.created42), incidents, new Set());
    expect(n).toMatchObject({ title: 'Incident n° 42 · Nouvel incident', category: 'INCIDENT_CREATED', severity: 'CRITICAL', zoneId: 3, incidentId: 42, anomalyId: 'anom-42', read: false });
    expect(n.message).toContain('Un nouvel incident a été créé.');
    expect(n.message).toContain("Type d'anomalie : Fuite probable.");
    expect(n.message).toContain('Fuite probable détectée.');
  });

  it('sans incident connu : criticité inconnue, zone issue du message, rien d’inventé', () => {
    const n = toItem(entry(RAW.assigned41), new Map(), new Set());
    expect(n.severity).toBeNull();
    expect(n.zoneId).toBe(2);
    expect(n.anomalyId).toBeNull();
  });

  it('indique le destinataire d’une affectation', () => {
    expect(toItem(entry(RAW.assigned41), incidents, new Set()).message).toContain('test-technicien');
  });

  it('un message inconnu est affiché tel quel, catégorie « autre »', () => {
    const n = toItem(entry(RAW.unknown), incidents, new Set());
    expect(n).toMatchObject({ title: RAW.unknown, message: RAW.unknown, category: 'OTHER', incidentId: null });
  });

  it('tronque un titre trop long et conserve le texte intégral dans le message', () => {
    const long = 'x'.repeat(200);
    const n = toItem(entry(long), incidents, new Set());
    expect(n.title.length).toBe(78);
    expect(n.message).toBe(long);
  });

  it('reprend l’état de lecture', () => {
    expect(toItem(entry(RAW.created42, 'k9'), incidents, new Set(['k9'])).read).toBe(true);
  });

  it('prend la date de l’événement quand le service en fournit une', () => {
    const json = JSON.stringify({ eventType: 'INCIDENT_CLOSED', incidentId: 5, occurredAt: '2026-11-20T08:00:00Z' });
    expect(toItem(entry(json), new Map(), new Set()).at).toBe('2026-11-20T08:00:00Z');
  });
});

describe('compteurs', () => {
  it('compte total, non lues, lues et critiques', () => {
    const items = [item({ read: false, severity: 'CRITICAL' }), item({ read: true, severity: 'CRITICAL' }), item({ read: false, severity: 'LOW' })];
    expect(countItems(items)).toEqual({ total: 3, unread: 2, read: 1, critical: 2 });
    expect(countItems([])).toEqual({ total: 0, unread: 0, read: 0, critical: 0 });
  });
});

describe('filtres et recherche', () => {
  const items = [
    item({ key: 'a', title: 'Incident n° 42 · Nouvel incident', category: 'INCIDENT_CREATED', severity: 'CRITICAL', zoneId: 3, at: iso(-HOUR), read: false, index: 3 }),
    item({ key: 'b', title: 'Incident n° 41 · Affectation', category: 'INCIDENT_ASSIGNED', severity: 'HIGH', zoneId: 2, at: iso(-2 * DAY), read: true, index: 2, assignee: 'technicien' }),
    item({ key: 'c', title: 'Incident n° 39 · Résolution', category: 'INCIDENT_RESOLVED', severity: null, zoneId: 1, at: null, read: false, index: 1 }),
    item({ key: 'd', title: 'Message libre', category: 'OTHER', severity: 'LOW', zoneId: null, at: iso(-40 * DAY), read: true, index: 0 }),
  ];
  const keys = (patch: Partial<NotificationFilters>) => applyFilters(items, f(patch), NOW, zoneName).map((i) => i.key);

  it('sans filtre : tout, du plus récent au plus ancien, sans date en dernier', () => {
    expect(keys({})).toEqual(['a', 'b', 'd', 'c']);
  });

  it('onglets lues et non lues', () => {
    expect(keys({ tab: 'unread' })).toEqual(['a', 'c']);
    expect(keys({ tab: 'read' })).toEqual(['b', 'd']);
  });

  it('catégorie, criticité (dont « non précisée »), zone', () => {
    expect(keys({ category: 'INCIDENT_ASSIGNED' })).toEqual(['b']);
    expect(keys({ severity: 'CRITICAL' })).toEqual(['a']);
    expect(keys({ severity: 'unknown' })).toEqual(['c']);
    expect(keys({ zoneId: 3 })).toEqual(['a']);
  });

  it('période : les messages sans date sont exclus', () => {
    expect(keys({ period: 'today' })).toEqual(['a']);
    expect(keys({ period: '7d' })).toEqual(['a', 'b']);
    expect(keys({ period: '30d' })).toEqual(['a', 'b']);
    expect(keys({ period: 'all' })).toEqual(['a', 'b', 'd', 'c']);
  });

  it('recherche sans casse ni accents, sur titre, zone, destinataire et numéro', () => {
    expect(keys({ query: 'AFFECTATION' })).toEqual(['b']);
    expect(keys({ query: 'zone est' })).toEqual(['a']);
    expect(keys({ query: 'TECHNICIEN' })).toEqual(['b']);
    expect(keys({ query: '39' })).toEqual(['c']);
    expect(keys({ query: 'zzz' })).toEqual([]);
  });

  it('filtres combinés', () => {
    expect(keys({ tab: 'unread', severity: 'CRITICAL', period: 'today' })).toEqual(['a']);
    expect(keys({ tab: 'read', severity: 'CRITICAL' })).toEqual([]);
  });

  it('tri croissant', () => {
    expect(keys({ order: 'asc' })).toEqual(['c', 'd', 'b', 'a']);
  });

  it('détecte les filtres actifs', () => {
    expect(hasActiveFilters(NO_FILTERS)).toBe(false);
    expect(hasActiveFilters(f({ query: '  ' }))).toBe(false);
    expect(hasActiveFilters(f({ tab: 'unread' }))).toBe(true);
    expect(hasActiveFilters(f({ order: 'asc' }))).toBe(false);
  });

  it('le tri ne modifie pas la liste d’origine', () => {
    const copy = [...items];
    sortItems(items, 'asc');
    expect(items).toEqual(copy);
  });
});

describe('regroupement chronologique', () => {
  const at = (offset: number) => item({ at: iso(offset) });

  it('aujourd’hui, hier, cette semaine, plus anciennes, sans date', () => {
    const groups = groupByDay([at(-HOUR), at(-DAY), at(-3 * DAY), at(-20 * DAY), item({ at: null })], NOW);
    expect(groups.map((g) => g.key)).toEqual(['today', 'yesterday', 'week', 'older', 'undated']);
    expect(groups.map((g) => g.label)).toEqual(["Aujourd'hui", 'Hier', 'Cette semaine', 'Plus anciennes', 'Date non fournie par le service']);
  });

  it('n’affiche pas les groupes vides, et inverse l’ordre en tri croissant', () => {
    const items = [at(-HOUR), item({ at: null })];
    expect(groupByDay(items, NOW).map((g) => g.key)).toEqual(['today', 'undated']);
    expect(groupByDay(items, NOW, 'asc').map((g) => g.key)).toEqual(['undated', 'today']);
  });

  it('une date invalide est traitée comme absente', () => {
    expect(groupByDay([item({ at: 'pas une date' })], NOW)[0].key).toBe('undated');
  });
});

describe('pagination et horodatage relatif', () => {
  it('pagine et ramène une page hors bornes dans les bornes', () => {
    const list = Array.from({ length: 45 }, (_, i) => i);
    expect(paginateItems(list, 1, 20).items[0]).toBe(20);
    expect(paginateItems(list, 99, 20).page).toBe(2);
    expect(paginateItems(list, -3, 20).page).toBe(0);
    expect(paginateItems([], 0, 20)).toEqual({ items: [], page: 0, total: 0 });
  });

  it('formate l’horodatage relatif', () => {
    expect(relativeTime(null, NOW)).toBe('Date inconnue');
    expect(relativeTime('nimporte', NOW)).toBe('Date inconnue');
    expect(relativeTime(iso(-10_000), NOW)).toBe("à l'instant");
    expect(relativeTime(iso(-12 * 60_000), NOW)).toBe('il y a 12 min');
    expect(relativeTime(iso(-2 * HOUR), NOW)).toBe('il y a 2 h');
    expect(relativeTime(iso(-DAY), NOW).startsWith('hier ')).toBe(true);
    expect(/^\d{2}\/\d{2} \d{2}:\d{2}$/.test(relativeTime(iso(-10 * DAY), NOW))).toBe(true);
  });
});
