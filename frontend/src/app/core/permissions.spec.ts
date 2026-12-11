import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Route, Router, provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { routes } from '../app.routes';
import { AuthService } from './auth.service';
import { CanAccessDirective } from './can-access.directive';
import { AppShell } from './layout/app-shell';
import { EVENT_SOURCE_FACTORY } from './notification-stream';
import { PAGE_ROLES, PageKey, Role, canAccessPage, homePath, roleLabel } from './permissions';

/** Menu attendu par rôle, dans l'ordre d'affichage. Toute page absente doit être masquée (pas grisée). */
const EXPECTED_MENU: Record<Role, string[]> = {
  administrateur: [
    '/dashboard', '/assets', '/thresholds', '/rules', '/telemetry', '/alerts', '/notifications',
    '/incidents', '/interventions', '/reports', '/observability', '/administration', '/audit',
  ],
  superviseur: [
    '/dashboard', '/rules', '/telemetry', '/alerts', '/notifications', '/incidents',
    '/interventions', '/reports', '/observability', '/audit',
  ],
  operateur: ['/dashboard', '/rules', '/telemetry', '/alerts', '/notifications', '/incidents'],
  technicien: ['/interventions', '/notifications'],
};

const ROLES = Object.keys(EXPECTED_MENU) as Role[];

const hasAny = (mine: string[]) => (wanted: string[]) => wanted.some((r) => mine.includes(r));

function auth(mine: string[], loggedIn = true) {
  return { username: 'u', isLoggedIn: () => loggedIn, hasAnyRole: hasAny(mine), logout() {} };
}

function renderShell(mine: string[]): HTMLElement {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({
    imports: [AppShell],
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AuthService, useValue: auth(mine) },
      { provide: EVENT_SOURCE_FACTORY, useValue: () => ({ onopen: null, onerror: null, onmessage: null, close() {} }) },
    ],
  });
  const fixture = TestBed.createComponent(AppShell);
  fixture.detectChanges();
  return fixture.nativeElement;
}

/** Route d'une page (premier chemin qui la porte). */
function routeOf(path: string): Route {
  const route = routes.find((r) => r.path === path);
  if (!route) throw new Error('route absente : ' + path);
  return route;
}

describe('Permissions : menu latéral par rôle', () => {
  for (const role of ROLES) {
    it(`${role} : le menu ne contient que ses pages, dans l'ordre`, () => {
      const el = renderShell([role]);
      const links = Array.from(el.querySelectorAll('nav a')).map((a) => a.getAttribute('href'));
      expect(links).toEqual(EXPECTED_MENU[role]);
    });
  }

  it('aucune entrée grisée ou désactivée : chaque entrée du menu est un vrai lien', () => {
    for (const role of ROLES) {
      const el = renderShell([role]);
      const nav = el.querySelector('nav')!;
      expect(nav.querySelectorAll('.cursor-default, [aria-disabled], [disabled]').length, role).toBe(0);
      expect(nav.children.length, role).toBe(EXPECTED_MENU[role].length);
    }
  });

  it('le rôle affiché sous le nom correspond au rôle connecté', () => {
    expect(renderShell(['technicien']).querySelector('[data-testid="user-role"]')?.textContent).toBe('Technicien');
    expect(renderShell(['operateur']).querySelector('[data-testid="user-role"]')?.textContent).toBe('Opérateur');
    expect(renderShell(['superviseur']).querySelector('[data-testid="user-role"]')?.textContent).toBe('Superviseur réseau');
    expect(renderShell(['administrateur']).querySelector('[data-testid="user-role"]')?.textContent).toBe('Administrateur');
  });

  it('roleLabel retient le rôle le plus élevé', () => {
    expect(roleLabel(hasAny(['technicien', 'administrateur']))).toBe('Administrateur');
    expect(roleLabel(hasAny([]))).toBe('Utilisateur');
  });
});

describe('Permissions : guards alignés sur le menu (accès direct par URL)', () => {
  const PATHS: Record<PageKey, string> = {
    dashboard: 'dashboard', incidents: 'incidents', alerts: 'alerts', notifications: 'notifications',
    assets: 'assets', thresholds: 'thresholds', rules: 'rules', telemetry: 'telemetry',
    interventions: 'interventions', reports: 'reports', observability: 'observability',
    administration: 'administration', audit: 'audit',
  };
  const extra: Array<[string, PageKey]> = [['incidents/:id', 'incidents'], ['telemetry/:sensorId', 'telemetry']];
  const entries: Array<[string, PageKey]> = [...(Object.entries(PATHS).map(([k, p]) => [p, k]) as Array<[string, PageKey]>), ...extra];

  function runGuards(path: string, mine: string[], loggedIn = true): unknown {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideRouter([]), { provide: AuthService, useValue: auth(mine, loggedIn) }] });
    const router = TestBed.inject(Router);
    const guards = routeOf(path).canActivate ?? [];
    expect(guards.length, `${path} doit garder un guard`).toBeGreaterThan(0);
    for (const guard of guards) {
      const result = TestBed.runInInjectionContext(() => (guard as any)({} as any, {} as any));
      if (result !== true) return router.serializeUrl(result);
    }
    return true;
  }

  for (const [path, page] of entries) {
    it(`/${path} : seuls les rôles du menu passent, les autres vont sur /forbidden`, () => {
      for (const role of ROLES) {
        const allowed = canAccessPage(page, hasAny([role]));
        expect(runGuards(path, [role]), `${role} sur /${path}`).toBe(allowed ? true : '/forbidden');
      }
      expect(runGuards(path, ['administrateur'], false), 'non connecté').toBe('/login');
    });
  }

  it('chaque page du menu a une route protégée', () => {
    for (const page of Object.keys(PAGE_ROLES) as PageKey[]) {
      expect(routeOf(PATHS[page]).canActivate?.length, page).toBeGreaterThan(0);
    }
  });
});

@Component({
  imports: [CanAccessDirective],
  template: `<a *appCanAccess="'assets'" data-testid="assets">Actifs</a><a *appCanAccess="'incidents'" data-testid="incidents">Incidents</a>`,
})
class Host {}

describe('CanAccessDirective', () => {
  function render(mine: string[]): HTMLElement {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [Host], providers: [{ provide: AuthService, useValue: auth(mine) }] });
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  it('retire du DOM un lien vers une page non autorisée', () => {
    const el = render(['operateur']);
    expect(el.querySelector('[data-testid="assets"]')).toBeNull();
    expect(el.querySelector('[data-testid="incidents"]')).not.toBeNull();
  });

  it('affiche le lien quand le rôle y a droit', () => {
    expect(render(['administrateur']).querySelector('[data-testid="assets"]')).not.toBeNull();
  });
});

describe("Accueil par rôle", () => {
  it("ouvre les missions pour un technicien seul", () => expect(homePath(hasAny(["technicien"]))).toBe("/interventions"));
  it("conserve la supervision pour un profil mixte", () => expect(homePath(hasAny(["technicien", "superviseur"]))).toBe("/dashboard"));
});
