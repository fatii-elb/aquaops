import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { NotificationCenterStore } from '../../features/notifications-center/notification-center.store';
import { counts, dto, page } from '../../features/notifications-center/notification.fixtures';
import { AuthService } from '../auth.service';
import { EVENT_SOURCE_FACTORY, STREAM_TICKET_PROVIDER } from '../notification-stream';
import { AppShell } from './app-shell';

class FakeSource {
  onopen: ((e: Event) => void) | null = null;
  onerror: ((e: Event) => void) | null = null;
  onmessage: ((e: MessageEvent) => void) | null = null;
  readyState = 1;
  close(): void {}
  push(data: unknown, lastEventId = ''): void {
    this.onmessage?.({ data: JSON.stringify(data), lastEventId } as MessageEvent);
  }
}

describe('AppShell : cloche et menu reliés au centre de notifications', () => {
  let fixture: ComponentFixture<AppShell>;
  let el: HTMLElement;
  let source: FakeSource;
  let urls: string[];
  let http: HttpTestingController;

  afterEach(() => {
    vi.useRealTimers();
  });

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] });
    source = new FakeSource();
    urls = [];
    TestBed.configureTestingModule({
      imports: [AppShell],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { username: 'alice', hasAnyRole: () => false, logout() {} } },
        { provide: EVENT_SOURCE_FACTORY, useValue: (url: string) => (urls.push(url), source) },
        { provide: STREAM_TICKET_PROVIDER, useValue: () => of('ticket-1') },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AppShell);
    el = fixture.nativeElement;
    fixture.detectChanges();
    // Ouverture du flux : la cloche relit le résumé et les dernières notifications.
    source.onopen?.(new Event('open'));
    vi.advanceTimersByTime(300);
    http.expectOne('/api/notifications/summary').flush(counts({ total: 3, unread: 2, read: 1 }));
    http.expectOne((r) => r.url === '/api/notifications' && r.params.get('size') === '5').flush(
      page([dto({ id: 11, title: 'Incident #41 affecté' }), dto({ id: 10, title: 'Nouvel incident #40', read: true })]),
    );
    fixture.detectChanges();
  });

  const push = (id: number, title: string) => {
    source.push(dto({ id, title }), String(id));
    fixture.detectChanges();
  };

  it('l’entrée Notifications du menu est un lien vers /notifications', () => {
    expect(el.querySelector('nav a[href="/notifications"]')).not.toBeNull();
  });

  it('ouvre le flux avec un ticket, jamais avec le jeton', () => {
    expect(urls).toEqual(['/api/notifications/subscribe?ticket=ticket-1']);
  });

  it('affiche le nombre de non lues du service sur la cloche et dans le menu, et l’augmente en direct', () => {
    expect(el.querySelector('[data-testid="bell-count"]')!.textContent!.trim()).toBe('2');
    expect(el.querySelector('[data-testid="nav-unread"]')!.textContent!.trim()).toBe('2');
    push(12, 'Nouvel incident #42');
    expect(el.querySelector('[data-testid="bell-count"]')!.textContent!.trim()).toBe('3');
  });

  it('propose un aperçu des dernières notifications avec accès direct et lien « Voir toutes »', () => {
    push(12, 'Nouvel incident #42');
    el.querySelector<HTMLElement>('[data-testid="bell-count"]')!.closest('button')!.click();
    fixture.detectChanges();
    const items = Array.from(el.querySelectorAll('[data-testid="bell-item"]'));
    expect(items).toHaveLength(3);
    expect(items[0].textContent).toContain('Nouvel incident #42');
    expect(items[0].getAttribute('href')).toBe('/notifications?n=12');
    expect(el.querySelector('[data-testid="bell-see-all"]')!.getAttribute('href')).toBe('/notifications');
  });

  it('après « tout marquer comme lu », la cloche n’affiche plus de compteur', () => {
    TestBed.inject(NotificationCenterStore).markAllRead();
    http.expectOne('/api/notifications/read-all').flush({ updated: 2 });
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="bell-count"]')).toBeNull();
    expect(el.querySelector('[data-testid="nav-unread"]')).toBeNull();
  });
});
