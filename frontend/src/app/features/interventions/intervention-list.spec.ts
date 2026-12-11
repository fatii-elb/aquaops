import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../../core/auth.service';
import { InterventionList } from './intervention-list';

const planned = { id: 3, incidentId: 7, team: null, assignedTo: null, status: 'PLANNED', createdAt: '2026-11-11T10:00:00Z' };

describe('InterventionList', () => {
  let http: HttpTestingController;

  function create(roles: string[], closed = false) {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { username: 'tech1', hasAnyRole: (wanted: string[]) => wanted.some((r) => roles.includes(r)) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(InterventionList);
    fixture.componentRef.setInput('incidentId', 7);
    fixture.componentRef.setInput('incidentClosed', closed);
    fixture.detectChanges();
    http.expectOne((r) => r.url === '/api/assets/interventions' && r.params.get('incidentId') === '7').flush(roles.includes('technicien') ? [{ ...planned, assignedTo: 'tech1' }, { ...planned, id: 4, assignedTo: 'tech2' }] : [planned]);
    fixture.detectChanges();
    return fixture;
  }

  it('superviseur : une mission non affectée ne propose aucune deuxième saisie', () => {
    const el: HTMLElement = create(['superviseur']).nativeElement;
    expect(el.querySelector('[data-testid="create-intervention"]')).toBeNull();
    expect(el.querySelector('[data-testid="assign-intervention"]')).toBeNull();
    expect(el.querySelector('[data-testid="advance-intervention"]')).toBeNull();
    expect(el.querySelector('[data-testid="intervention-status"]')?.textContent).toContain('Planifiée');
  });

  it('technicien : ne voit ni Créer ni Affecter, mais voit Démarrer', () => {
    const el: HTMLElement = create(['technicien']).nativeElement;
    expect(el.querySelector('[data-testid="create-intervention"]')).toBeNull();
    expect(el.querySelector('[data-testid="assign-intervention"]')).toBeNull();
    expect(el.querySelectorAll('[data-testid="advance-intervention"]')).toHaveLength(1);
  });

  it('opérateur : aucune action (ni Créer, ni Affecter, ni Démarrer)', () => {
    const el: HTMLElement = create(['operateur']).nativeElement;
    expect(el.querySelector('[data-testid="create-intervention"]')).toBeNull();
    expect(el.querySelector('[data-testid="assign-intervention"]')).toBeNull();
    expect(el.querySelector('[data-testid="advance-intervention"]')).toBeNull();
  });

  it('incident clos : pas de bouton Créer', () => {
    const el: HTMLElement = create(['superviseur'], true).nativeElement;
    expect(el.querySelector('[data-testid="create-intervention"]')).toBeNull();
  });

  it('Démarrer envoie PUT IN_PROGRESS ; un 403 affiche le message de refus', () => {
    const fixture = create(['technicien']);
    const el: HTMLElement = fixture.nativeElement;
    (el.querySelector('[data-testid="advance-intervention"]') as HTMLButtonElement).click();
    const req = http.expectOne('/api/assets/interventions/3/status');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ status: 'IN_PROGRESS' });
    req.flush({}, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="intervention-error"]')?.textContent).toContain('Action refusée');
  });
});