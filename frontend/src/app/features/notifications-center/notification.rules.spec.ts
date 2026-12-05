import { describe, expect, it } from 'vitest';
import { dto } from './notification.fixtures';
import { NO_FILTERS, NotificationFilters } from './notification.model';
import { groupByDay, groupKeyOf, hasActiveFilters, incidentStatusLabel, matchesFilters, relativeTime, startOfDay, toItem, toQueryParams } from './notification.rules';

const NOW = Date.parse('2026-11-25T12:00:00');
const iso = (offsetMs: number) => new Date(NOW + offsetMs).toISOString();
const f = (patch: Partial<NotificationFilters>): NotificationFilters => ({ ...NO_FILTERS, ...patch });

describe('toItem', () => {
  it('reprend la notification du service, sans rien inventer', () => {
    const item = toItem(dto({ id: 7, type: 'INCIDENT_ASSIGNED', severity: 'HIGH', title: 'Incident #42 affecté', message: 'Affecté à tech1.', zoneId: 3, incidentId: 42, anomalyId: 'a', sensorId: 5, incidentStatus: 'ASSIGNED', assignedTo: 'tech1', actor: 'sup1', occurredAt: '2026-11-25T10:00:00Z', read: true, payload: '{}' }));
    expect(item).toEqual({
      key: '7', id: 7, title: 'Incident #42 affecté', message: 'Affecté à tech1.', category: 'INCIDENT_ASSIGNED', severity: 'HIGH',
      at: '2026-11-25T10:00:00Z', zoneId: 3, incidentId: 42, anomalyId: 'a', sensorId: 5, incidentStatus: 'ASSIGNED',
      assignee: 'tech1', actor: 'sup1', read: true, payload: '{}',
    });
  });

  it('type inconnu : catégorie « autre » ; criticité inconnue : nulle', () => {
    const item = toItem(dto({ id: 1, type: 'FUTUR', severity: 'ENORME' as never }));
    expect(item.category).toBe('OTHER');
    expect(item.severity).toBeNull();
    expect(item.payload).toBeNull();
  });

  it('une anomalie détectée garde sa catégorie', () => {
    expect(toItem(dto({ id: 2, type: 'ANOMALY_DETECTED', category: 'ANOMALY' })).category).toBe('ANOMALY_DETECTED');
  });
});

describe('toQueryParams', () => {
  it('sans filtre : page, taille et tri seulement', () => {
    expect(toQueryParams(NO_FILTERS, 2, 20, NOW)).toEqual({ page: '2', size: '20', sort: 'occurredAt,desc' });
  });

  it('traduit chaque filtre en paramètre du service', () => {
    const params = toQueryParams(f({ query: '  fuite ', tab: 'unread', category: 'ANOMALY_DETECTED', severity: 'unknown', zoneId: 3, period: 'today', order: 'asc' }), 0, 10, NOW);
    expect(params).toEqual({
      page: '0', size: '10', sort: 'occurredAt,asc', q: 'fuite', read: 'false', type: 'ANOMALY_DETECTED', severity: 'UNKNOWN', zoneId: '3',
      from: new Date(startOfDay(NOW)).toISOString(),
    });
    expect(toQueryParams(f({ tab: 'read', severity: 'CRITICAL', period: '7d' }), 0, 10, NOW)).toMatchObject({ read: 'true', severity: 'CRITICAL', from: iso(-7 * 86_400_000) });
    expect(toQueryParams(f({ period: '30d' }), 0, 10, NOW)['from']).toBe(iso(-30 * 86_400_000));
  });

  it('limite la recherche à 100 caractères', () => {
    expect(toQueryParams(f({ query: 'x'.repeat(150) }), 0, 10, NOW)['q']).toHaveLength(100);
  });
});

describe('matchesFilters', () => {
  const live = toItem(dto({ id: 9, type: 'INCIDENT_CREATED', severity: 'CRITICAL', title: 'Nouvel incident #9', message: 'Fuite zone 3.', zoneId: 3, occurredAt: iso(-1000) }));

  it('une notification reçue en direct correspond ou non aux filtres affichés', () => {
    expect(matchesFilters(live, NO_FILTERS, NOW)).toBe(true);
    expect(matchesFilters(live, f({ tab: 'unread', severity: 'CRITICAL', zoneId: 3, period: 'today', query: 'FUITE' }), NOW)).toBe(true);
    expect(matchesFilters(live, f({ tab: 'read' }), NOW)).toBe(false);
    expect(matchesFilters(live, f({ severity: 'unknown' }), NOW)).toBe(false);
    expect(matchesFilters(live, f({ category: 'ANOMALY_DETECTED' }), NOW)).toBe(false);
    expect(matchesFilters(live, f({ zoneId: 2 }), NOW)).toBe(false);
    expect(matchesFilters(live, f({ query: 'pompe' }), NOW)).toBe(false);
  });
});

describe('filtres actifs, statut, regroupement, horodatage', () => {
  it('détecte les filtres actifs (le tri n’en est pas un)', () => {
    expect(hasActiveFilters(NO_FILTERS)).toBe(false);
    expect(hasActiveFilters(f({ order: 'asc' }))).toBe(false);
    expect(hasActiveFilters(f({ query: ' ' }))).toBe(false);
    expect(hasActiveFilters(f({ zoneId: 1 }))).toBe(true);
    expect(hasActiveFilters(f({ period: 'today' }))).toBe(true);
  });

  it('libellé de l’état d’un incident', () => {
    expect(incidentStatusLabel('IN_PROGRESS')).toBe('En cours');
    expect(incidentStatusLabel('AUTRE')).toBe('AUTRE');
    expect(incidentStatusLabel(null)).toBe('—');
  });

  it('aujourd’hui, hier, cette semaine, plus anciennes, date inconnue', () => {
    expect(groupKeyOf(iso(-60_000), NOW)).toBe('today');
    expect(groupKeyOf(iso(-20 * 3_600_000), NOW)).toBe('yesterday');
    expect(groupKeyOf(iso(-3 * 86_400_000), NOW)).toBe('week');
    expect(groupKeyOf(iso(-30 * 86_400_000), NOW)).toBe('older');
    expect(groupKeyOf(null, NOW)).toBe('undated');
    expect(groupKeyOf('pas une date', NOW)).toBe('undated');
  });

  it('regroupe en gardant l’ordre du service et inverse les groupes en tri croissant', () => {
    const items = [toItem(dto({ id: 1, occurredAt: iso(-60_000) })), toItem(dto({ id: 2, occurredAt: iso(-120_000) })), toItem(dto({ id: 3, occurredAt: iso(-20 * 3_600_000) }))];
    const groups = groupByDay(items, NOW);
    expect(groups.map((g) => g.key)).toEqual(['today', 'yesterday']);
    expect(groups[0].items.map((i) => i.id)).toEqual([1, 2]);
    expect(groupByDay(items, NOW, 'asc').map((g) => g.key)).toEqual(['yesterday', 'today']);
  });

  it('formate l’horodatage relatif', () => {
    expect(relativeTime(iso(-10_000), NOW)).toBe("à l'instant");
    expect(relativeTime(iso(-12 * 60_000), NOW)).toBe('il y a 12 min');
    expect(relativeTime(iso(-3 * 3_600_000), NOW)).toBe('il y a 3 h');
    expect(relativeTime(iso(-20 * 3_600_000), NOW)).toMatch(/^hier \d\d:\d\d$/);
    expect(relativeTime(iso(-5 * 86_400_000), NOW)).toMatch(/^\d\d\/\d\d \d\d:\d\d$/);
    expect(relativeTime(null, NOW)).toBe('Date inconnue');
  });
});
