import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { NotificationStream } from '../../core/notification-stream';
import { NotificationCenterStore } from './notification-center.store';
import { counts, dto, page, sample } from './notification.fixtures';
import { NO_FILTERS } from './notification.model';

const NOW = Date.now();
const iso = (offsetMs: number) => new Date(NOW + offsetMs).toISOString();
const LIST = '/api/notifications';

describe('NotificationCenterStore', () => {
  let http: HttpTestingController;
  let store: NotificationCenterStore;
  let stream: NotificationStream;

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] });
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    stream = TestBed.inject(NotificationStream);
    store = TestBed.inject(NotificationCenterStore);
    // Ouverture du flux : la cloche relit le résumé et les dernières notifications.
    stream.opened$.next();
    vi.advanceTimersByTime(300);
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  /** Répond au résumé et à l'aperçu de la cloche (5 dernières). */
  function answerStartup(summary = counts({ total: 4, unread: 3, read: 1, critical: 1, criticalUnread: 1 }), recent = sample(iso)): void {
    http.expectOne(`${LIST}/summary`).flush(summary);
    http.expectOne((r) => r.url === LIST && r.params.get('size') === '5').flush(page(recent));
  }

  const listRequest = (): TestRequest => http.expectOne((r) => r.url === LIST && r.params.get('size') !== '5');

  const live = (n: Parameters<typeof dto>[0]) => stream.received$.next({ id: 1, text: n.title ?? '', severity: 'info', incidentId: null, receivedAt: iso(0), dto: dto(n) });

  it('à l’ouverture du flux : résumé et dernières notifications pour la cloche', () => {
    answerStartup();
    expect(store.unreadCount()).toBe(3);
    expect(store.counts().critical).toBe(1);
    expect(store.latest(2).map((n) => n.id)).toEqual([104, 103]);
    http.verify();
  });

  it('charge la page demandée avec les filtres traduits en paramètres', () => {
    answerStartup();
    store.query({ ...NO_FILTERS, tab: 'unread', severity: 'CRITICAL', zoneId: 3, query: 'fuite' }, 1, 10);
    const req = listRequest();
    expect(req.request.params.get('page')).toBe('1');
    expect(req.request.params.get('size')).toBe('10');
    expect(req.request.params.get('read')).toBe('false');
    expect(req.request.params.get('severity')).toBe('CRITICAL');
    expect(req.request.params.get('zoneId')).toBe('3');
    expect(req.request.params.get('q')).toBe('fuite');
    req.flush(page(sample(iso).slice(0, 2), 12, 1, 10));
    expect(store.items().map((n) => n.id)).toEqual([104, 103]);
    expect(store.totalElements()).toBe(12);
    expect(store.loaded()).toBe(true);
    expect(store.loading()).toBe(false);
    expect(store.lastSync()).not.toBeNull();
  });

  it('un échec garde les notifications déjà affichées et expose l’erreur ; un succès l’efface', () => {
    answerStartup();
    store.load();
    listRequest().flush(page(sample(iso)));
    store.load();
    listRequest().flush({}, { status: 503, statusText: 'indisponible' });
    expect(store.items()).toHaveLength(4);
    expect(store.error()).not.toBeNull();
    expect(store.loading()).toBe(false);
    store.load();
    listRequest().flush(page(sample(iso)));
    expect(store.error()).toBeNull();
  });

  it('annule la requête devenue inutile quand les filtres changent', () => {
    answerStartup();
    store.load();
    store.query({ ...NO_FILTERS, zoneId: 2 }, 0, 20);
    const reqs = http.match((r) => r.url === LIST && r.params.get('size') === '20');
    expect(reqs).toHaveLength(2);
    expect(reqs[0].cancelled).toBe(true);
    reqs[1].flush(page([sample(iso)[1]]));
    expect(store.items().map((n) => n.id)).toEqual([103]);
  });

  it('une notification reçue en direct met à jour la cloche, les compteurs et la première page', () => {
    answerStartup();
    store.load();
    listRequest().flush(page(sample(iso)));
    live({ id: 200, severity: 'CRITICAL', title: 'Nouvel incident #50', occurredAt: iso(0) });
    expect(store.items()[0].id).toBe(200);
    expect(store.totalElements()).toBe(5);
    expect(store.latest(1)[0].id).toBe(200);
    expect(store.unreadCount()).toBe(4);
    expect(store.counts().critical).toBe(2);
    // Une rafale ne relit les compteurs exacts qu'une fois
    live({ id: 201, occurredAt: iso(0) });
    vi.advanceTimersByTime(400);
    http.expectOne(`${LIST}/summary`).flush(counts({ total: 6, unread: 5 }));
    http.expectOne((r) => r.url === LIST && r.params.get('size') === '5').flush(page([]));
    expect(store.unreadCount()).toBe(5);
    http.verify();
  });

  it('une notification en direct qui ne correspond pas aux filtres n’entre pas dans la liste', () => {
    answerStartup();
    store.query({ ...NO_FILTERS, zoneId: 2 }, 0, 20);
    listRequest().flush(page([sample(iso)[1]]));
    live({ id: 300, zoneId: 3, occurredAt: iso(0) });
    expect(store.items().map((n) => n.id)).toEqual([103]);
    expect(store.latest(1)[0].id).toBe(300);
  });

  it('marque comme lu puis non lu, avec mise à jour immédiate des compteurs', () => {
    answerStartup();
    store.load();
    listRequest().flush(page(sample(iso)));
    store.setRead('101', true);
    expect(store.items().find((n) => n.id === 101)!.read).toBe(true);
    expect(store.counts().unread).toBe(2);
    expect(store.counts().criticalUnread).toBe(0);
    const put = http.expectOne(`${LIST}/101/read`);
    expect(put.request.method).toBe('PUT');
    put.flush(dto({ id: 101, read: true }));
    store.setRead('101', false);
    const del = http.expectOne(`${LIST}/101/read`);
    expect(del.request.method).toBe('DELETE');
    del.flush(dto({ id: 101 }));
    expect(store.items().find((n) => n.id === 101)!.read).toBe(false);
    expect(store.counts().unread).toBe(3);
  });

  it('annule la lecture si le service la refuse et signale l’erreur', () => {
    answerStartup();
    store.load();
    listRequest().flush(page(sample(iso)));
    store.setRead('103', true);
    http.expectOne(`${LIST}/103/read`).flush({}, { status: 500, statusText: 'erreur' });
    expect(store.items().find((n) => n.id === 103)!.read).toBe(false);
    expect(store.counts().unread).toBe(3);
    expect(store.actionError()).not.toBeNull();
  });

  it('tout marquer comme lu', () => {
    answerStartup();
    store.load();
    listRequest().flush(page(sample(iso)));
    store.markAllRead();
    const req = http.expectOne(`${LIST}/read-all`);
    expect(req.request.method).toBe('POST');
    req.flush({ updated: 3 });
    expect(store.items().every((n) => n.read)).toBe(true);
    expect(store.recent().every((n) => n.read)).toBe(true);
    expect(store.unreadCount()).toBe(0);
  });

  it('ouvre une notification avec son détail et l’historique de son incident', () => {
    answerStartup();
    store.open(101);
    http.expectOne(`${LIST}/101`).flush(dto({ id: 101, incidentId: 42, payload: '{"eventVersion":"1"}' }));
    const related = http.expectOne((r) => r.url === LIST && r.params.get('incidentId') === '42');
    expect(related.request.params.get('sort')).toBe('occurredAt,asc');
    related.flush(page([dto({ id: 101, incidentId: 42 }), dto({ id: 102, incidentId: 42 })]));
    expect(store.opened()!.payload).toBe('{"eventVersion":"1"}');
    expect(store.related().map((n) => n.id)).toEqual([102]);
  });
});
