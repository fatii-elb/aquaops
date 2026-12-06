import { EVENT_SOURCE_FACTORY } from '../../core/notification-stream';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { AuthService } from '../../core/auth.service';
import { Audit } from './audit';
import { actionLabel, entityLabel, entityLink } from './audit-format';
import { AuditDataSource } from './audit-data-source';
import { AuditEntry, AuditPage, AuditQuery } from './audit.model';

const row = (id: number, entityType: string, entityId: string | null, action = 'UPDATE'): AuditEntry => ({
  id, occurredAt: '2027-01-20T10:00:00Z', actor: 'sup1', actorRole: 'superviseur', action, entityType, entityId,
  details: 'LEAK_PROBABLE : version 2', source: 'rule-events',
});

class FixedSource extends AuditDataSource {
  calls = 0;
  fail = true;
  constructor(private rows: AuditEntry[], failFirst = false) {
    super();
    this.fail = failFirst;
  }
  search(query: AuditQuery): Observable<AuditPage> {
    this.calls++;
    if (this.fail) {
      this.fail = false;
      return throwError(() => new HttpErrorResponse({ status: 0 }));
    }
    return of({ content: this.rows, page: query.page, size: query.size, totalElements: this.rows.length, totalPages: 1 });
  }
  actions(): Observable<string[]> {
    return of(['RULE_UPDATED']);
  }
}

async function render(source: FixedSource, roles: string[]) {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      { provide: AuditDataSource, useValue: source },
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AuthService, useValue: { username: 'sup', hasAnyRole: (w: string[]) => w.some((r) => roles.includes(r)), logout: () => undefined } },
      { provide: EVENT_SOURCE_FACTORY, useValue: () => ({ onopen: null, onerror: null, onmessage: null, close() {} }) },
    ],
  });
  const fixture = TestBed.createComponent(Audit);
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
  return { fixture, root: fixture.nativeElement as HTMLElement };
}

describe('Journal d\'audit : règles et liens vers les objets', () => {
  it('libellés des événements de règles', () => {
    expect(actionLabel('RULE_UPDATED')).toBe('Règle modifiée');
    expect(actionLabel('RULE_ACCESS_DENIED')).toBe('Accès aux règles refusé');
    expect(entityLabel('RULE')).toBe('Règle de détection');
  });

  it('entityLink : incident, intervention, règle ; actifs réservés à l\'administrateur', () => {
    const sup = (r: string[]) => r.includes('superviseur');
    const admin = (r: string[]) => r.includes('administrateur');
    expect(entityLink('INCIDENT', '42', sup)).toEqual({ commands: ['/incidents', '42'] });
    expect(entityLink('INTERVENTION', '7', sup)).toEqual({ commands: ['/interventions'], queryParams: { intervention: '7' } });
    expect(entityLink('RULE', '12', sup)).toEqual({ commands: ['/rules'], queryParams: { rule: '12' } });
    expect(entityLink('SENSOR', '3', sup)).toBeNull();
    expect(entityLink('SENSOR', '3', admin)).toEqual({ commands: ['/assets'] });
    expect(entityLink('RULE', null, sup)).toBeNull();
    expect(entityLink('RULE', 'abc', sup)).toBeNull();
    expect(entityLink('USER', '1', admin)).toBeNull();
  });

  it('une ligne de règle a un lien vers la règle, avec auteur et détails', async () => {
    const { root } = await render(new FixedSource([row(1, 'RULE', '12', 'RULE_UPDATED')]), ['superviseur']);
    const link = root.querySelector('[data-testid="entity-link"]') as HTMLAnchorElement;
    expect(link.getAttribute('href')).toBe('/rules?rule=12');
    expect(link.textContent).toContain('Règle de détection n° 12');
    expect(root.textContent).toContain('Règle modifiée');
    expect(root.textContent).toContain('LEAK_PROBABLE : version 2');
  });

  it('un refus d\'accès sans objet n\'a pas de lien', async () => {
    const { root } = await render(new FixedSource([row(2, 'RULE', null, 'RULE_ACCESS_DENIED')]), ['administrateur']);
    expect(root.querySelector('[data-testid="entity-link"]')).toBeNull();
    expect(root.textContent).toContain('Accès aux règles refusé');
  });

  it('erreur de chargement : bouton Réessayer qui relance la requête', async () => {
    const source = new FixedSource([row(3, 'INCIDENT', '5')], true);
    const { fixture, root } = await render(source, ['superviseur']);
    expect(root.querySelector('[data-testid="error"]')?.textContent).toContain('injoignable');
    (root.querySelector('[data-testid="retry"]') as HTMLButtonElement).click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(source.calls).toBe(2);
    expect(root.querySelector('[data-testid="error"]')).toBeNull();
    expect(root.querySelectorAll('[data-testid="row"]')).toHaveLength(1);
  });
});
