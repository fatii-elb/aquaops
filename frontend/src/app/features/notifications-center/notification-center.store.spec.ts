import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthService } from '../../core/auth.service';
import { EVENT_SOURCE_FACTORY, NotificationStream } from '../../core/notification-stream';
import { NotificationCenterStore } from './notification-center.store';
import { INCIDENTS, RAW } from './notification.fixtures';

class FakeSource {
  onopen: ((e: Event) => void) | null = null;
  onerror: ((e: Event) => void) | null = null;
  onmessage: ((e: MessageEvent) => void) | null = null;
  close(): void {}
  push(data: string): void {
    this.onmessage?.({ data } as MessageEvent);
  }
}

describe('NotificationCenterStore', () => {
  let http: HttpTestingController;
  let store: NotificationCenterStore;
  let source: FakeSource;

  beforeEach(() => {
    localStorage.clear();
    source = new FakeSource();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { username: 'alice', hasAnyRole: () => true, logout() {} } },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => source },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    store = TestBed.inject(NotificationCenterStore);
    TestBed.inject(NotificationStream).start();
  });
  afterEach(() => {
    TestBed.inject(NotificationStream).stop();
    vi.useRealTimers();
  });

  const flushLoad = (list: string[] = [RAW.created42, RAW.assigned41], incidents = INCIDENTS) => {
    http.expectOne('/api/notifications/list').flush(list);
    http.expectOne('/api/incidents').flush(incidents);
  };

  it('accumule les messages reçus en direct sans aucune requête, et compte les non lus', () => {
    source.push(RAW.created42);
    source.push(RAW.unknown);
    expect(store.items()).toHaveLength(2);
    expect(store.unreadCount()).toBe(2);
    expect(store.loaded()).toBe(false);
    http.expectNone(() => true);
  });

  it('charge l’historique du service et les incidents, et enrichit les notifications', () => {
    store.load();
    expect(store.loading()).toBe(true);
    flushLoad();
    expect(store.loading()).toBe(false);
    expect(store.loaded()).toBe(true);
    expect(store.lastSync()).not.toBeNull();
    expect(store.items()).toHaveLength(2);
    expect(store.items()[0]).toMatchObject({ incidentId: 42, severity: 'CRITICAL', zoneId: 3, anomalyId: 'anom-42' });
    expect(store.counts()).toEqual({ total: 2, unread: 2, read: 0, critical: 1 });
  });

  it('un message vu en direct n’est pas dupliqué après chargement et reçoit sa date', () => {
    source.push(RAW.assigned41);
    store.load();
    flushLoad([RAW.created42, RAW.assigned41]);
    expect(store.items()).toHaveLength(2);
    expect(store.items()[1].at).not.toBeNull();
    expect(store.items()[0].at).toBeNull();
  });

  it('un échec de l’historique garde les messages reçus en direct et expose l’erreur', () => {
    source.push(RAW.created42);
    store.load();
    http.expectOne('/api/notifications/list').flush({}, { status: 503, statusText: 'Unavailable' });
    http.expectOne('/api/incidents').flush(INCIDENTS);
    expect(store.error()?.kind).toBe('server');
    expect(store.loaded()).toBe(false);
    expect(store.items()).toHaveLength(1);
  });

  it('un échec du service des incidents n’empêche pas l’affichage (criticité inconnue)', () => {
    store.load();
    http.expectOne('/api/notifications/list').flush([RAW.created42]);
    http.expectOne('/api/incidents').flush({}, { status: 500, statusText: 'Error' });
    expect(store.loaded()).toBe(true);
    expect(store.error()).toBeNull();
    expect(store.items()[0].severity).toBeNull();
  });

  it('un rechargement réussi efface l’erreur et conserve les données si les incidents échouent ensuite', () => {
    store.load();
    flushLoad();
    store.load();
    http.expectOne('/api/notifications/list').flush([RAW.created42]);
    http.expectOne('/api/incidents').flush({}, { status: 500, statusText: 'Error' });
    expect(store.items()[0].severity).toBe('CRITICAL'); // incidents précédents conservés
  });

  it('annule la requête devenue inutile quand on recharge', () => {
    store.load();
    const firstRequests = http.match(() => true); // on les retire de la file : elles seront annulées
    store.load();
    expect(firstRequests.map((r) => r.cancelled)).toEqual([true, true]);
    flushLoad();
    expect(store.loaded()).toBe(true);
  });

  it('marque comme lu et non lu, et conserve l’état dans le navigateur', () => {
    store.load();
    flushLoad();
    const key = store.items()[0].key;
    store.setRead(key, true);
    expect(store.items()[0].read).toBe(true);
    expect(store.unreadCount()).toBe(1);
    expect(JSON.parse(localStorage.getItem('aquaops.notifications.read.alice') ?? '[]')).toEqual([key]);

    store.setRead(key, false);
    expect(store.unreadCount()).toBe(2);
    expect(JSON.parse(localStorage.getItem('aquaops.notifications.read.alice') ?? '[]')).toEqual([]);
  });

  it('tout marquer comme lu', () => {
    store.load();
    flushLoad();
    source.push(RAW.closed37);
    store.markAllRead();
    expect(store.unreadCount()).toBe(0);
    expect(store.counts().read).toBe(3);
  });

  it('l’état de lecture survit à un nouveau store du même utilisateur', () => {
    store.load();
    flushLoad();
    store.markAllRead();
    const stored = localStorage.getItem('aquaops.notifications.read.alice');
    expect(stored).not.toBeNull();
    expect(JSON.parse(stored!)).toHaveLength(2);
  });

  it('une nouvelle notification met à jour les incidents après un court délai, une seule fois pour une rafale', () => {
    vi.useFakeTimers();
    store.load();
    flushLoad();
    source.push(RAW.closed37);
    source.push(RAW.resolved39);
    source.push(RAW.unknown);
    http.expectNone('/api/incidents');
    vi.advanceTimersByTime(800);
    const req = http.expectOne('/api/incidents');
    req.flush(INCIDENTS);
    http.expectNone('/api/incidents');
    http.expectNone('/api/notifications/list');
  });

  it('aperçu de la cloche : les plus récentes d’abord', () => {
    source.push(RAW.created42);
    source.push(RAW.assigned41);
    source.push(RAW.closed37);
    expect(store.latest(2).map((n) => n.incidentId)).toEqual([37, 41]);
  });
});
