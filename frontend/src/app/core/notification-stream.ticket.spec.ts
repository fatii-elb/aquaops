import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { EVENT_SOURCE_FACTORY, EventSourceLike, NotificationStream, STREAM_TICKET_PROVIDER, parseNotification } from './notification-stream';

class FakeSource implements EventSourceLike {
  onopen: ((event: Event) => void) | null = null;
  onerror: ((event: Event) => void) | null = null;
  onmessage: ((event: MessageEvent) => void) | null = null;
  readyState = 1;
  constructor(readonly url: string) {}
  close(): void {}
  push(data: unknown, lastEventId: string): void {
    this.onmessage?.({ data: JSON.stringify(data), lastEventId } as MessageEvent);
  }
}

const DTO = {
  id: 41, type: 'INCIDENT_CREATED', category: 'INCIDENT', severity: 'CRITICAL', title: 'Nouvel incident #42', message: 'Incident #42 ouvert.',
  source: 'incident-events', zoneId: 3, incidentId: 42, anomalyId: null, sensorId: null, incidentStatus: 'OPEN', assignedTo: null, actor: null,
  occurredAt: '2026-12-05T10:00:00Z', createdAt: '2026-12-05T10:00:00Z', read: false, readAt: null,
};

describe('NotificationStream : flux sécurisé par ticket (T-11)', () => {
  let sources: FakeSource[];
  let tickets: Array<() => Observable<string | null>>;
  let stream: NotificationStream;

  beforeEach(() => {
    vi.useFakeTimers();
    sources = [];
    let n = 0;
    tickets = [];
    TestBed.configureTestingModule({
      providers: [
        { provide: EVENT_SOURCE_FACTORY, useValue: (url: string) => { const s = new FakeSource(url); sources.push(s); return s; } },
        { provide: STREAM_TICKET_PROVIDER, useValue: () => (tickets.length ? tickets.shift()!() : of(`t${++n}`)) },
      ],
    });
    stream = TestBed.inject(NotificationStream);
  });
  afterEach(() => {
    stream.stop();
    vi.useRealTimers();
  });

  const last = () => sources[sources.length - 1];
  const close = () => { last().readyState = 2; last().onerror?.(new Event('error')); };

  it('ouvre le flux avec un ticket dans l’URL, jamais avec le jeton', () => {
    stream.start();
    expect(sources.map((s) => s.url)).toEqual(['/api/notifications/subscribe?ticket=t1']);
  });

  it('rouvre avec un nouveau ticket et le dernier identifiant reçu, pour récupérer les notifications manquées', () => {
    stream.start();
    last().push(DTO, '41');
    close();
    vi.advanceTimersByTime(1000);
    expect(last().url).toBe('/api/notifications/subscribe?ticket=t2&lastEventId=41');
  });

  it('un ticket refusé (401, réseau) relance avec un délai croissant', () => {
    tickets.push(() => throwError(() => new Error('401')), () => throwError(() => new Error('401')));
    stream.start();
    expect(sources).toHaveLength(0);
    expect(stream.retryInMs()).toBe(1000);
    vi.advanceTimersByTime(1000);
    expect(stream.retryInMs()).toBe(2000);
    vi.advanceTimersByTime(2000);
    expect(sources).toHaveLength(1);
    expect(last().url).toContain('ticket=t1');
  });

  it('start n’ouvre pas deux flux pendant la demande de ticket', () => {
    let release!: (v: string) => void;
    tickets.push(() => new Observable<string>((sub) => { release = (v) => { sub.next(v); sub.complete(); }; }));
    stream.start();
    stream.start();
    release('tA');
    expect(sources.map((s) => s.url)).toEqual(['/api/notifications/subscribe?ticket=tA']);
  });

  it('signale chaque ouverture (les compteurs sont alors relus)', () => {
    const opened = vi.fn();
    stream.opened$.subscribe(opened);
    stream.start();
    last().onopen?.(new Event('open'));
    expect(opened).toHaveBeenCalledTimes(1);
  });

  it('lit une notification structurée : titre, criticité, incident', () => {
    const received: unknown[] = [];
    stream.received$.subscribe((n) => received.push(n));
    stream.start();
    last().push(DTO, '41');
    expect(stream.toasts()[0].text).toBe('Nouvel incident #42');
    expect(stream.toasts()[0].severity).toBe('critique');
    expect(stream.toasts()[0].incidentId).toBe(42);
    expect((received[0] as { dto: { id: number } }).dto.id).toBe(41);
  });

  it('parseNotification : criticité haute = alerte, autres = info', () => {
    expect(parseNotification(JSON.stringify({ ...DTO, severity: 'HIGH' })).severity).toBe('alerte');
    expect(parseNotification(JSON.stringify({ ...DTO, severity: null, incidentId: null })).incidentId).toBeNull();
  });
});

describe('STREAM_TICKET_PROVIDER par défaut', () => {
  it('demande le ticket par POST /api/notifications/stream-ticket (le jeton est ajouté par l’intercepteur)', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    let value: string | null = null;
    TestBed.inject(STREAM_TICKET_PROVIDER)().subscribe((v) => (value = v));
    const req = http.expectOne('/api/notifications/stream-ticket');
    expect(req.request.method).toBe('POST');
    req.flush({ value: 'abc', expiresAt: '2026-12-05T10:00:30Z' });
    expect(value).toBe('abc');
  });

  it('une source de remplacement n’a pas besoin de ticket', () => {
    TestBed.configureTestingModule({ providers: [{ provide: EVENT_SOURCE_FACTORY, useValue: () => new FakeSource('x') }] });
    let value: string | null | undefined;
    TestBed.inject(STREAM_TICKET_PROVIDER)().subscribe((v) => (value = v));
    expect(value).toBeNull();
  });
});
