import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { NotificationCenterStore } from '../../features/notifications-center/notification-center.store';
import { RAW } from '../../features/notifications-center/notification.fixtures';
import { AuthService } from '../auth.service';
import { EVENT_SOURCE_FACTORY } from '../notification-stream';
import { AppShell } from './app-shell';

class FakeSource {
  onopen: ((e: Event) => void) | null = null;
  onerror: ((e: Event) => void) | null = null;
  onmessage: ((e: MessageEvent) => void) | null = null;
  close(): void {}
  push(data: string): void {
    this.onmessage?.({ data } as MessageEvent);
  }
}

describe('AppShell : cloche et menu reliés au centre de notifications', () => {
  let fixture: ComponentFixture<AppShell>;
  let el: HTMLElement;
  let source: FakeSource;
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    source = new FakeSource();
    TestBed.configureTestingModule({
      imports: [AppShell],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { username: 'alice', hasAnyRole: () => false, logout() {} } },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => source },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AppShell);
    el = fixture.nativeElement;
    fixture.detectChanges();
  });

  const push = (raw: string) => {
    source.push(raw);
    fixture.detectChanges();
  };

  it('l’entrée Notifications du menu est un lien vers /notifications', () => {
    expect(el.querySelector('nav a[href="/notifications"]')).not.toBeNull();
  });

  it('n’envoie aucune requête tant que la page Notifications n’est pas ouverte', () => {
    push(RAW.created42);
    http.expectNone(() => true);
  });

  it('affiche le nombre de notifications non lues sur la cloche et dans le menu', () => {
    push(RAW.created42);
    push(RAW.assigned41);
    expect(el.querySelector('[data-testid="bell-count"]')!.textContent!.trim()).toBe('2');
    expect(el.querySelector('[data-testid="nav-unread"]')!.textContent!.trim()).toBe('2');
  });

  it('propose un aperçu des dernières notifications avec accès direct et lien « Voir toutes »', () => {
    push(RAW.created42);
    push(RAW.assigned41);
    el.querySelector<HTMLElement>('[data-testid="bell-count"]')!.closest('button')!.click();
    fixture.detectChanges();
    const items = Array.from(el.querySelectorAll('[data-testid="bell-item"]'));
    expect(items).toHaveLength(2);
    expect(items[0].textContent).toContain('Incident n° 41');
    expect(items[0].getAttribute('href')).toContain('/notifications?n=');
    expect(el.querySelector('[data-testid="bell-see-all"]')!.getAttribute('href')).toBe('/notifications');
  });

  it('une notification lue ne compte plus sur la cloche', () => {
    push(RAW.created42);
    expect(el.querySelector('[data-testid="bell-count"]')).not.toBeNull();
    const store = TestBed.inject(NotificationCenterStore);
    store.markAllRead();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="bell-count"]')).toBeNull();
    expect(el.querySelector('[data-testid="nav-unread"]')).toBeNull();
  });
});
