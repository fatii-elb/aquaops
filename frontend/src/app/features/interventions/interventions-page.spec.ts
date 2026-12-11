import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth.service';
import { EVENT_SOURCE_FACTORY } from '../../core/notification-stream';
import { InterventionsPage } from './interventions-page';

const row = (over = {}) => ({ id: 3, incidentId: 7, team: null, assignedTo: null, status: 'PLANNED', createdAt: '2027-01-05T10:00:00Z', ...over });
const page = (content: unknown[], total = content.length) => ({ content, page: 0, size: 20, totalElements: total, totalPages: Math.ceil(total / 20) });

describe('InterventionsPage', () => {
  let http: HttpTestingController;

  function create(roles: string[], username = 'tech1', queryParams: Record<string, string> = {}) {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(queryParams) } } },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => ({ onopen: null, onerror: null, onmessage: null, close() {} }) },
        { provide: AuthService, useValue: { username, hasAnyRole: (w: string[]) => w.some((r) => roles.includes(r)), logout: () => undefined } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(InterventionsPage);
    fixture.detectChanges();
    return fixture;
  }

  const searches = () => http.match((r) => r.url === '/api/assets/interventions/search');

  it('charge la première page au démarrage', () => {
    const fixture = create(['superviseur']);
    const [req] = searches();
    expect(req.request.params.get('page')).toBe('0');
    expect(req.request.params.get('size')).toBe('20');
    req.flush(page([row()]));
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelectorAll('[data-testid="row"]').length).toBe(1);
    expect(el.querySelector('[data-testid="status"]')?.textContent).toContain('Planifiée');
    expect(el.querySelector('[data-testid="incident-link"]')?.getAttribute('href')).toBe('/incidents/7');
  });

  it('liste vide : message, pas de tableau', () => {
    const fixture = create(['superviseur']);
    searches()[0].flush(page([]));
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-testid="state-empty"]')).not.toBeNull();
    expect(el.querySelector('table')).toBeNull();
  });

  it('403 : message d\'accès refusé, avec bouton Réessayer', () => {
    const fixture = create(['operateur']);
    searches()[0].flush({}, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-testid="state-error"]')?.textContent).toContain('Accès refusé');
    expect(el.querySelector('[data-testid="state-retry"]')).not.toBeNull();
  });

  it('erreur réseau : le bouton Réessayer relance la requête', () => {
    const fixture = create(['superviseur']);
    searches()[0].error(new ProgressEvent('error'), { status: 0 });
    fixture.detectChanges();
    (fixture.nativeElement.querySelector('[data-testid="state-retry"]') as HTMLButtonElement).click();
    expect(searches().length).toBe(1);
  });

  it('les filtres sont combinés dans la requête', () => {
    const fixture = create(['superviseur']);
    searches()[0].flush(page([]));
    fixture.detectChanges();
    const cmp = fixture.componentInstance as unknown as Record<string, unknown>;
    Object.assign(cmp, { q: 'nord', status: 'IN_PROGRESS', team: 'Equipe A', assignedTo: 'tech2', incidentId: '12', from: '2027-01-01', to: '2027-01-31' });
    (fixture.nativeElement.querySelector('[data-testid="apply"]') as HTMLButtonElement).click();
    const [req] = searches();
    const p = req.request.params;
    expect(p.get('q')).toBe('nord');
    expect(p.get('status')).toBe('IN_PROGRESS');
    expect(p.get('team')).toBe('Equipe A');
    expect(p.get('assignedTo')).toBe('tech2');
    expect(p.get('incidentId')).toBe('12');
    expect(p.get('from')).toBe('2027-01-01T00:00:00Z');
    expect(p.get('to')).toBe('2027-01-31T23:59:59Z');
    expect(p.get('page')).toBe('0');
  });

  it('« Mes interventions » filtre sur son propre nom', () => {
    const fixture = create(['superviseur'], 'sup1');
    searches()[0].flush(page([]));
    fixture.detectChanges();
    (fixture.componentInstance as unknown as { mineOnly: boolean }).mineOnly = true;
    (fixture.nativeElement.querySelector('[data-testid="apply"]') as HTMLButtonElement).click();
    expect(searches()[0].request.params.get('assignedTo')).toBe('sup1');
  });

  it('période incohérente : aucune requête, message d\'erreur', () => {
    const fixture = create(['superviseur']);
    searches()[0].flush(page([]));
    fixture.detectChanges();
    Object.assign(fixture.componentInstance as unknown as Record<string, unknown>, { from: '2027-02-01', to: '2027-01-01' });
    (fixture.nativeElement.querySelector('[data-testid="apply"]') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(searches().length).toBe(0);
    expect(fixture.nativeElement.querySelector('[data-testid="state-error"]')?.textContent).toContain('date de début');
  });

  it('superviseur : voit Affecter ; l\'affectation envoie PUT puis recharge', () => {
    const fixture = create(['superviseur']);
    searches()[0].flush(page([row()]));
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const inputs = el.querySelectorAll<HTMLInputElement>('tbody input');
    inputs[0].value = 'Equipe Nord';
    inputs[1].value = 'tech1';
    (el.querySelector('[data-testid="assign"]') as HTMLButtonElement).click();
    const put = http.expectOne('/api/assets/interventions/3/assign');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ team: 'Equipe Nord', assignedTo: 'tech1' });
    put.flush(row({ team: 'Equipe Nord' }));
    expect(searches().length).toBe(1);
  });

  it('technicien : pas d\'Affecter, Démarrer seulement sur ses interventions', () => {
    const fixture = create(['technicien'], 'tech1');
    searches()[0].flush(page([row({ assignedTo: 'tech1' }), row({ id: 4, assignedTo: 'tech2' })]));
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-testid="assign"]')).toBeNull();
    expect(el.querySelector('[data-testid="filter-technician"]')).toBeNull();
    expect(el.querySelectorAll('[data-testid="advance"]').length).toBe(1);
    expect(el.querySelector('[data-testid="mission-cards"]')).not.toBeNull();
    expect(el.querySelectorAll('[data-testid="row"]').length).toBe(1);
  });

  it('technicien : le contexte est chargé à la demande depuis le service incidents', () => {
    const fixture = create(['technicien'], 'tech1');
    searches()[0].flush(page([row({ assignedTo: 'tech1' })]));
    fixture.detectChanges();
    http.expectNone('/api/incidents/7');
    (fixture.nativeElement.querySelector('[data-testid="mission-context"]') as HTMLButtonElement).click();
    http.expectOne('/api/incidents/7').flush({ id: 7, zoneId: 12, type: 'PUMP_FAULT', priority: 'HIGH', sensorId: 'S-2', description: 'Contrôler la pompe' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="mission-context-details"]')?.textContent).toContain('Contrôler la pompe');
  });

  it('Démarrer envoie PUT IN_PROGRESS ; un 403 affiche le message de refus', () => {
    const fixture = create(['technicien'], 'tech1');
    searches()[0].flush(page([row({ assignedTo: 'tech1' })]));
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    (el.querySelector('[data-testid="advance"]') as HTMLButtonElement).click();
    const req = http.expectOne('/api/assets/interventions/3/status');
    expect(req.request.body).toEqual({ status: 'IN_PROGRESS' });
    req.flush({}, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="action-error"]')?.textContent).toContain('Action refusée');
  });

  it('intervention terminée : aucune action', () => {
    const fixture = create(['superviseur']);
    searches()[0].flush(page([row({ status: 'DONE', team: 'A' })]));
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-testid="advance"]')).toBeNull();
    expect(el.querySelector('[data-testid="assign"]')).toBeNull();
  });

  it('lien du journal d\'audit (?intervention=ID) : filtre exact sur ce numéro, réinitialisable', () => {
    const fixture = create(['superviseur'], 'sup1', { intervention: '3' });
    const [req] = searches();
    expect(req.request.params.get('id')).toBe('3');
    req.flush(page([row()]));
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="linked"]')?.textContent).toContain('INT-3');
    (fixture.nativeElement.querySelector('[data-testid="reset"]') as HTMLButtonElement).click();
    expect(searches()[0].request.params.has('id')).toBe(false);
  });
});
