import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { AuthService } from '../auth.service';
import { EVENT_SOURCE_FACTORY } from '../notification-stream';
import { AppShell } from './app-shell';

describe('AppShell : liens des pages d\'attente (FE-6)', () => {
  it('Tableau de bord, Incidents, Alertes et Notifications sont des liens pour tous les rôles', () => {
    TestBed.configureTestingModule({
      imports: [AppShell],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { username: 'u', hasAnyRole: () => false, logout() {} } },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => ({ onopen: null, onerror: null, onmessage: null, close() {} }) },
      ],
    });
    const fixture = TestBed.createComponent(AppShell);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    // Télémétrie, Rapports et Observabilité ont un guard de rôle : ils ne sont plus proposés à un rôle sans droit.
    for (const href of ['/dashboard', '/incidents', '/alerts', '/notifications']) {
      expect(el.querySelector(`nav a[href="${href}"]`), href).not.toBeNull();
    }
    for (const href of ['/telemetry', '/reports', '/observability']) {
      expect(el.querySelector(`nav a[href="${href}"]`), href).toBeNull();
    }
  });

  it('Observabilité est masquée pour un rôle sans droit (FE-11)', () => {
    TestBed.configureTestingModule({
      imports: [AppShell],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { username: 'u', hasAnyRole: () => false, logout() {} } },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => ({ onopen: null, onerror: null, onmessage: null, close() {} }) },
      ],
    });
    const fixture = TestBed.createComponent(AppShell);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('nav a[href="/observability"]')).toBeNull();
  });

  it('Observabilité est visible pour un superviseur (FE-11)', () => {
    TestBed.configureTestingModule({
      imports: [AppShell],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { username: 'u', hasAnyRole: (roles: string[]) => roles.includes('superviseur'), logout() {} } },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => ({ onopen: null, onerror: null, onmessage: null, close() {} }) },
      ],
    });
    const fixture = TestBed.createComponent(AppShell);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('nav a[href="/observability"]')).not.toBeNull();
  });
});
describe('AppShell : liens réservés selon le rôle (FE-4)', () => {
  function render(hasAnyRole: () => boolean): HTMLElement {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [AppShell],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { username: 'u', hasAnyRole, logout() {} } },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => ({ onopen: null, onerror: null, onmessage: null, close() {} }) },
      ],
    });
    const fixture = TestBed.createComponent(AppShell);
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  it('Réseau & Actifs, Administration et Journal d\'audit sont réservés aux rôles autorisés', () => {
    const restricted = ['/assets', '/administration', '/audit'];
    const sansRole = render(() => false);
    for (const href of restricted) expect(sansRole.querySelector(`nav a[href="${href}"]`), `sans rôle ${href}`).toBeNull();
    const avecRole = render(() => true);
    for (const href of restricted) expect(avecRole.querySelector(`nav a[href="${href}"]`), `avec rôle ${href}`).not.toBeNull();
  });
});
