import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { EVENT_SOURCE_FACTORY, EventSourceLike, NotificationStream } from './notification-stream';

class FakeSource implements EventSourceLike {
  onopen: ((event: Event) => void) | null = null;
  onerror: ((event: Event) => void) | null = null;
  onmessage: ((event: MessageEvent) => void) | null = null;
  readyState = 1;
  closed = false;
  close(): void {
    this.closed = true;
  }
  push(data: string): void {
    this.onmessage?.({ data } as MessageEvent);
  }
}

describe('NotificationStream : reconnexion et diffusion', () => {
  let sources: FakeSource[];
  let stream: NotificationStream;

  beforeEach(() => {
    vi.useFakeTimers();
    sources = [];
    TestBed.configureTestingModule({
      providers: [{ provide: EVENT_SOURCE_FACTORY, useValue: () => { const s = new FakeSource(); sources.push(s); return s; } }],
    });
    stream = TestBed.inject(NotificationStream);
  });
  afterEach(() => {
    stream.stop();
    vi.useRealTimers();
  });

  const last = () => sources[sources.length - 1];

  it('émet chaque notification reçue avec son texte brut', () => {
    const received: Array<{ text: string; raw?: string }> = [];
    stream.received$.subscribe((n) => received.push(n));
    stream.start();
    last().push('Événement: INCIDENT_CREATED - Incident 42 (Zone 3)');
    last().push('Message libre');
    expect(received.map((n) => n.raw)).toEqual(['Événement: INCIDENT_CREATED - Incident 42 (Zone 3)', 'Message libre']);
  });

  it('une coupure réseau (flux encore ouvert) laisse le navigateur se reconnecter : aucune réouverture manuelle', () => {
    stream.start();
    last().readyState = 0;
    last().onerror?.(new Event('error'));
    vi.advanceTimersByTime(60_000);
    expect(sources).toHaveLength(1);
    expect(stream.connected()).toBe(false);
    expect(stream.retryInMs()).toBeNull();
  });

  it('un flux fermé par le navigateur est rouvert avec un délai croissant : 1 s, 2 s, 4 s', () => {
    stream.start();
    const fail = () => { last().readyState = 2; last().onerror?.(new Event('error')); };

    fail();
    expect(stream.retryInMs()).toBe(1000);
    vi.advanceTimersByTime(999);
    expect(sources).toHaveLength(1);
    vi.advanceTimersByTime(1);
    expect(sources).toHaveLength(2);
    expect(sources[0].closed).toBe(true);

    fail();
    expect(stream.retryInMs()).toBe(2000);
    vi.advanceTimersByTime(2000);
    expect(sources).toHaveLength(3);

    fail();
    expect(stream.retryInMs()).toBe(4000);
  });

  it('le délai est plafonné à 30 s', () => {
    stream.start();
    for (let i = 0; i < 8; i++) {
      last().readyState = 2;
      last().onerror?.(new Event('error'));
      vi.advanceTimersByTime(30_000);
    }
    last().readyState = 2;
    last().onerror?.(new Event('error'));
    expect(stream.retryInMs()).toBe(30_000);
  });

  it('une connexion réussie remet le délai à zéro', () => {
    stream.start();
    last().readyState = 2;
    last().onerror?.(new Event('error'));
    vi.advanceTimersByTime(1000);
    last().onopen?.(new Event('open'));
    expect(stream.connected()).toBe(true);
    expect(stream.retryInMs()).toBeNull();

    last().readyState = 2;
    last().onerror?.(new Event('error'));
    expect(stream.retryInMs()).toBe(1000);
  });

  it('stop annule la reconnexion programmée', () => {
    stream.start();
    last().readyState = 2;
    last().onerror?.(new Event('error'));
    stream.stop();
    vi.advanceTimersByTime(60_000);
    expect(sources).toHaveLength(1);
    expect(stream.retryInMs()).toBeNull();
  });
});
