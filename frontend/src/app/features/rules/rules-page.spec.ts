import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth.service';
import { EVENT_SOURCE_FACTORY } from '../../core/notification-stream';
import { RuleView } from './rules.model';
import { RulesPage } from './rules-page';

const settings = () => ({
  operator: 'AND', windowSeconds: 10, persistenceSeconds: 10, cooldownSeconds: null, hysteresisPercent: null,
  minSensors: null, silenceSeconds: null, assetState: null,
  conditions: [
    { quantity: 'PRESSURE', comparator: 'LT', value: 2, aggregate: 'MAX', windowSeconds: 10 },
    { quantity: 'FLOW', comparator: 'GT', value: 40, aggregate: 'LAST', windowSeconds: 10 },
  ],
});

const rule = (over: Partial<RuleView> = {}): RuleView => ({
  id: 1, code: 'LEAK_PROBABLE', name: 'Fuite probable', description: null, type: 'MULTI_CRITERIA', scope: 'DEFAULT',
  zoneId: null, severity: 'CRITICAL', enabled: true, version: 1, settings: settings() as never,
  createdAt: '2027-01-05T10:00:00Z', updatedAt: '2027-01-05T10:00:00Z', updatedBy: 'adm1', ...over,
});

const page = (content: RuleView[]) => ({ content, page: 0, size: 20, totalElements: content.length, totalPages: 1 });

describe('RulesPage', () => {
  let http: HttpTestingController;

  function create(roles: string[], queryParams: Record<string, string> = {}) {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(queryParams) } } },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => ({ onopen: null, onerror: null, onmessage: null, close() {} }) },
        { provide: AuthService, useValue: { username: 'u', hasAnyRole: (w: string[]) => w.some((r) => roles.includes(r)), logout: () => undefined } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(RulesPage);
    fixture.detectChanges();
    http.match('/api/assets/zones').forEach((r) => r.flush([{ id: 3, name: 'Zone Nord' }]));
    return fixture;
  }

  const lists = () => http.match((r) => r.url === '/api/detection/rules');
  const el = (f: { nativeElement: HTMLElement }) => f.nativeElement;
  const q = (f: { nativeElement: HTMLElement }, id: string) => el(f).querySelector(`[data-testid="${id}"]`) as HTMLElement | null;
  const set = (f: { nativeElement: HTMLElement }, id: string, value: string) => {
    const input = q(f, id) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  };

  /** Ouvre le panneau d'une règle. whenStable : les champs ngModel d'un formulaire s'enregistrent en asynchrone. */
  async function open(roles: string[], r = rule()) {
    const f = create(roles);
    lists()[0].flush(page([r]));
    f.detectChanges();
    (q(f, 'row') as HTMLElement).click();
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    return f;
  }

  /** Choisit une valeur dans une liste déroulante comme le ferait l'utilisateur. */
  function choose(f: { nativeElement: HTMLElement }, id: string, value: string) {
    const select = q(f, id) as HTMLSelectElement;
    select.value = value;
    select.dispatchEvent(new Event('change'));
  }

  it('charge les modèles par défaut au démarrage (scope=DEFAULT, page 0)', () => {
    const f = create(['administrateur']);
    const [req] = lists();
    expect(req.request.params.get('scope')).toBe('DEFAULT');
    expect(req.request.params.get('page')).toBe('0');
    req.flush(page([rule()]));
    f.detectChanges();
    expect(el(f).querySelectorAll('[data-testid="row"]').length).toBe(1);
    expect(q(f, 'name')?.textContent).toContain('Fuite probable');
    expect(q(f, 'scope')?.textContent).toContain('Modèle par défaut');
    expect(q(f, 'enabled')?.textContent).toContain('Activée');
  });

  it('liste vide, erreur 403 et erreur réseau avec réessai', () => {
    let f = create(['operateur']);
    lists()[0].flush(page([]));
    f.detectChanges();
    expect(q(f, 'state-empty')).not.toBeNull();
    TestBed.resetTestingModule();

    f = create(['technicien']);
    lists()[0].flush({}, { status: 403, statusText: 'Forbidden' });
    f.detectChanges();
    expect(q(f, 'state-error')?.textContent).toContain('Accès refusé');
    TestBed.resetTestingModule();

    f = create(['superviseur']);
    lists()[0].error(new ProgressEvent('error'), { status: 0 });
    f.detectChanges();
    (q(f, 'state-retry') as HTMLButtonElement).click();
    expect(lists().length).toBe(1);
  });

  it('les filtres sont envoyés au serveur', async () => {
    const f = create(['superviseur']);
    lists()[0].flush(page([]));
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    set(f, 'filter-q', 'fuite');
    choose(f, 'filter-type', 'SILENCE');
    choose(f, 'filter-severity', 'HIGH');
    choose(f, 'filter-state', 'false');
    (q(f, 'apply') as HTMLButtonElement).click();
    const p = lists()[0].request.params;
    expect(p.get('q')).toBe('fuite');
    expect(p.get('type')).toBe('SILENCE');
    expect(p.get('severity')).toBe('HIGH');
    expect(p.get('enabled')).toBe('false');
  });

  it('vue par zone : règles effectives, héritée ou surchargée, filtrées localement', async () => {
    const f = create(['superviseur']);
    lists()[0].flush(page([]));
    (f.componentInstance as unknown as { changeView(v: string): void }).changeView('zone:3');
    http.expectOne('/api/detection/zones/3/rules/effective').flush([
      { inherited: true, rule: rule() },
      { inherited: false, rule: rule({ id: 2, code: 'LOW_LEVEL', name: 'Niveau bas', type: 'THRESHOLD', scope: 'ZONE', zoneId: 3, severity: 'LOW' }) },
    ]);
    f.detectChanges();
    const scopes = Array.from(el(f).querySelectorAll('[data-testid="scope"]')).map((x) => x.textContent?.trim());
    expect(scopes).toEqual(['Héritée', 'Surchargée']);
    await f.whenStable();
    f.detectChanges();
    choose(f, 'filter-type', 'THRESHOLD');
    f.detectChanges();
    expect(el(f).querySelectorAll('[data-testid="row"]').length).toBe(1);
  });

  it('opérateur : détail en lecture seule, champs désactivés, aucun bouton d\'écriture', async () => {
    const f = await open(['operateur']);
    expect(q(f, 'read-only')?.textContent).toContain('Lecture seule');
    expect((q(f, 'field-name') as HTMLInputElement).closest('fieldset')?.disabled).toBe(true);
    expect(q(f, 'save')).toBeNull();
    expect(q(f, 'toggle')).toBeNull();
  });

  it('superviseur : un modèle par défaut est en lecture seule avec message', async () => {
    const f = await open(['superviseur']);
    expect(q(f, 'read-only')?.textContent).toContain('administrateur');
    expect(q(f, 'save')).toBeNull();
  });

  it('administrateur : modifie un modèle — vérification, résumé avant/après, puis enregistrement avec version et motif', async () => {
    const f = await open(['administrateur']);
    set(f, 'field-persistence', '8');
    set(f, 'field-reason', 'Réseau ancien');
    (q(f, 'save') as HTMLButtonElement).click();
    const validate = http.expectOne('/api/detection/rules/validate');
    expect(validate.request.body.type).toBe('MULTI_CRITERIA');
    expect(validate.request.body.settings.persistenceSeconds).toBe(8);
    validate.flush({ valid: true, errors: [] });
    f.detectChanges();
    expect(q(f, 'confirm')).not.toBeNull();
    expect(q(f, 'change')?.textContent).toContain('Persistance (s) : 10 → 8');

    (q(f, 'confirm-save') as HTMLButtonElement).click();
    const put = http.expectOne('/api/detection/rules/1');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body.expectedVersion).toBe(1);
    expect(put.request.body.reason).toBe('Réseau ancien');
    expect(put.request.body.settings.persistenceSeconds).toBe(8);
    put.flush(rule({ version: 2 }));
    lists().forEach((r) => r.flush(page([rule({ version: 2 })])));
    f.detectChanges();
    expect(q(f, 'message')?.textContent).toContain('version 2');
  });

  it('sans motif : erreur locale, aucun appel au serveur', async () => {
    const f = await open(['administrateur']);
    set(f, 'field-persistence', '8');
    (q(f, 'save') as HTMLButtonElement).click();
    f.detectChanges();
    expect(http.match('/api/detection/rules/validate').length).toBe(0);
    expect(q(f, 'error-reason')).not.toBeNull();
  });

  it('aucune modification : message, aucun appel', async () => {
    const f = await open(['administrateur']);
    set(f, 'field-reason', 'rien');
    (q(f, 'save') as HTMLButtonElement).click();
    f.detectChanges();
    expect(q(f, 'panel-error')?.textContent).toContain('Aucune modification');
    expect(http.match('/api/detection/rules/validate').length).toBe(0);
  });

  it('valeur refusée par le serveur (400) : erreur affichée sur le champ', async () => {
    const f = await open(['administrateur']);
    set(f, 'field-persistence', '8');
    set(f, 'field-reason', 'x');
    (q(f, 'save') as HTMLButtonElement).click();
    http.expectOne('/api/detection/rules/validate').flush({
      valid: false, errors: [{ field: 'settings.persistenceSeconds', message: 'La persistance doit être au moins 1 s.' }],
    });
    f.detectChanges();
    expect(q(f, 'confirm')).toBeNull();
    expect(q(f, 'error-persistence')?.textContent).toContain('au moins 1 s');
  });

  it('conflit 409 : message, rien d\'écrasé, bouton Recharger relit la règle', async () => {
    const f = await open(['administrateur']);
    set(f, 'field-persistence', '8');
    set(f, 'field-reason', 'x');
    (q(f, 'save') as HTMLButtonElement).click();
    http.expectOne('/api/detection/rules/validate').flush({ valid: true, errors: [] });
    f.detectChanges();
    (q(f, 'confirm-save') as HTMLButtonElement).click();
    http.expectOne('/api/detection/rules/1').flush({ code: 'VERSION_CONFLICT', message: 'modifiée', currentVersion: 2 }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(q(f, 'conflict')).not.toBeNull();
    (q(f, 'reload') as HTMLButtonElement).click();
    http.expectOne('/api/detection/rules/1').flush(rule({ version: 2 }));
    lists().forEach((r) => r.flush(page([rule({ version: 2 })])));
    f.detectChanges();
    expect(q(f, 'conflict')).toBeNull();
  });

  it('désactiver exige un motif puis appelle PATCH avec la version', async () => {
    const f = await open(['administrateur']);
    (q(f, 'toggle') as HTMLButtonElement).click();
    f.detectChanges();
    await f.whenStable();
    (q(f, 'toggle-confirm') as HTMLButtonElement).click();
    f.detectChanges();
    expect(q(f, 'panel-error')?.textContent).toContain('motif');
    set(f, 'toggle-reason', 'Maintenance');
    (q(f, 'toggle-confirm') as HTMLButtonElement).click();
    const patch = http.expectOne('/api/detection/rules/1/enabled');
    expect(patch.request.method).toBe('PATCH');
    expect(patch.request.body).toEqual({ enabled: false, expectedVersion: 1, reason: 'Maintenance' });
    patch.flush(rule({ enabled: false, version: 2 }));
    lists().forEach((r) => r.flush(page([rule({ enabled: false, version: 2 })])));
    f.detectChanges();
    expect(q(f, 'message')?.textContent).toContain('désactivée');
  });

  it('règle héritée : création d\'une surcharge avec motif, puis ouverture de la surcharge', () => {
    const f = create(['superviseur']);
    lists()[0].flush(page([]));
    (f.componentInstance as unknown as { changeView(v: string): void }).changeView('zone:3');
    http.expectOne('/api/detection/zones/3/rules/effective').flush([{ inherited: true, rule: rule() }]);
    f.detectChanges();
    (q(f, 'row') as HTMLElement).click();
    f.detectChanges();
    expect(q(f, 'save')).toBeNull();
    (q(f, 'override') as HTMLButtonElement).click();
    f.detectChanges();
    set(f, 'override-reason', 'Zone sensible');
    (q(f, 'override-confirm') as HTMLButtonElement).click();
    const post = http.expectOne('/api/detection/rules');
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({ sourceRuleId: 1, zoneId: 3, reason: 'Zone sensible' });
    post.flush(rule({ id: 9, scope: 'ZONE', zoneId: 3 }));
    http.match('/api/detection/zones/3/rules/effective').forEach((r) => r.flush([]));
    f.detectChanges();
    expect(q(f, 'message')?.textContent).toContain('Surcharge créée');
    expect(q(f, 'save')).not.toBeNull();
  });

  it('historique : versions, avant/après et restauration avec motif', async () => {
    const f = await open(['administrateur']);
    (q(f, 'tab-history') as HTMLButtonElement).click();
    http.expectOne('/api/detection/rules/1/history').flush([
      { version: 2, changeType: 'UPDATE', author: 'adm1', authorRole: 'administrateur', reason: 'Réglage', restoredFrom: null,
        createdAt: '2027-01-06T10:00:00Z', changes: [{ field: 'settings.persistenceSeconds', before: '10', after: '25' }], snapshot: {} },
      { version: 1, changeType: 'CREATE', author: 'system', authorRole: null, reason: 'Valeurs initiales', restoredFrom: null,
        createdAt: '2027-01-05T10:00:00Z', changes: [], snapshot: {} },
    ]);
    f.detectChanges();
    expect(el(f).querySelectorAll('[data-testid="version"]').length).toBe(2);
    expect(q(f, 'diff')?.textContent).toContain('Persistance (s)');
    // La règle ouverte est en version 1 dans ce test : seule la v2 propose « Restaurer ».
    (q(f, 'restore') as HTMLButtonElement).click();
    f.detectChanges();
    (q(f, 'restore-confirm') as HTMLButtonElement).click();
    f.detectChanges();
    expect(q(f, 'panel-error')?.textContent).toContain('motif');
    set(f, 'restore-reason', 'Retour arrière');
    (q(f, 'restore-confirm') as HTMLButtonElement).click();
    const post = http.expectOne('/api/detection/rules/1/restore/2');
    expect(post.request.body).toEqual({ expectedVersion: 1, reason: 'Retour arrière' });
  });

  it('lien du journal d\'audit (?rule=ID) : ouvre directement la règle', () => {
    const f = create(['superviseur'], { rule: '1' });
    lists()[0].flush(page([]));
    http.expectOne('/api/detection/rules/1').flush(rule({ scope: 'ZONE', zoneId: 3 }));
    f.detectChanges();
    expect(q(f, 'panel')).not.toBeNull();
    expect(q(f, 'panel')?.textContent).toContain('Fuite probable');
  });

  it('lien vers une règle inconnue (404) : message clair, pas de panneau', () => {
    const f = create(['superviseur'], { rule: '999' });
    lists()[0].flush(page([]));
    http.expectOne('/api/detection/rules/999').flush({}, { status: 404, statusText: 'Not Found' });
    f.detectChanges();
    expect(q(f, 'panel')).toBeNull();
    expect(q(f, 'state-error')?.textContent).toContain('Impossible de trouver');
  });
});
