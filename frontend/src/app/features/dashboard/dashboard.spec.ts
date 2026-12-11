import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';
import { AuthService } from '../../core/auth.service';
import { EVENT_SOURCE_FACTORY } from '../../core/notification-stream';
import { FakeEventSource } from '../incidents/test-helpers';
import { Dashboard } from './dashboard';
import { DashboardApi } from './data/dashboard-api';
import { DashboardOverview, FilterState, Series, Weather } from './data/dashboard.model';

const overview = (patch: Partial<DashboardOverview> = {}): DashboardOverview => ({
  generatedAt: '2026-12-05T12:00:00Z',
  filters: {
    zoneId: null,
    type: null,
    severity: null,
    from: '2026-12-04T12:00:00Z',
    to: '2026-12-05T12:00:00Z',
  },
  kpis: {
    openIncidents: 3,
    criticalIncidents: 1,
    unassignedIncidents: 2,
    meanResolutionSeconds: 3600,
    openAnomalies: 2,
    activeSensors: 4,
    silentSensors: 1,
    totalSensors: 5,
    zonesByState: { NORMAL: 1, ALERTE: 0, CRITIQUE: 1 },
  },
  incidents: {
    total: 5,
    resolved: 2,
    byStatus: { OPEN: 2, RESOLVED: 2, CLOSED: 0 },
    byPriority: { CRITICAL: 2, HIGH: 1, MEDIUM: 0, LOW: 2 },
    byDay: [{ day: '2026-12-05', count: 5 }],
    recent: [
      {
        id: 9,
        zoneId: 1,
        sensorId: '11',
        type: 'LEAK_SUSPECTED',
        priority: 'CRITICAL',
        status: 'OPEN',
        assignee: null,
        createdAt: '2026-12-05T11:50:00Z',
      },
    ],
  },
  anomalies: {
    total: 4,
    resolved: 2,
    byType: { PUMP_FAULT: 3, SENSOR_SILENT: 1 },
    bySeverity: {},
    byDay: [{ day: '2026-12-05', count: 4 }],
  },
  zones: [
    {
      id: 1,
      name: 'Nord',
      state: 'CRITIQUE',
      openIncidents: 2,
      criticalIncidents: 1,
      openAnomalies: 1,
      sensorsTotal: 2,
      sensorsActive: 2,
      sensorsSilent: 0,
      pressureBar: 2.1,
      flowM3h: 40,
      levelM: null,
      pumpState: null,
      updatedAt: '2026-12-05T11:59:50Z',
    },
    {
      id: 2,
      name: 'Sud',
      state: 'NORMAL',
      openIncidents: 0,
      criticalIncidents: 0,
      openAnomalies: 0,
      sensorsTotal: 3,
      sensorsActive: 2,
      sensorsSilent: 1,
      pressureBar: null,
      flowM3h: null,
      levelM: 2.4,
      pumpState: 'NORMAL',
      updatedAt: null,
    },
  ],
  sources: {
    assets: { status: 'UP', message: null },
    incidents: { status: 'UP', message: null },
    detection: { status: 'UP', message: null },
    telemetry: { status: 'UP', message: null },
  },
  waterQuality: {
    ph: 7.2,
    turbidityNtu: 0.9,
    chlorineMgL: 0.5,
    status: 'NON_CONFORME',
    outOfRange: ['TURBIDITY'],
    measuredAt: '2026-12-05T11:59:55Z',
  },
  reservoirs: {
    count: 1,
    fillPercent: 83.3,
    storedM3: 833.3,
    capacityM3: 1000,
    tanks: [],
  },
  ...patch,
});

const series: Series = {
  type: 'PRESSURE',
  zoneId: null,
  sensorId: null,
  from: '2026-12-04T12:00:00Z',
  to: '2026-12-05T12:00:00Z',
  stepSeconds: 900,
  points: [{ t: '2026-12-05T10:00:00Z', avg: 2, min: 1.5, max: 2.5, count: 30 }],
};

const weather: Weather = {
  location: 'Rabat',
  temperatureC: 22.4,
  weatherCode: 0,
  description: 'Ciel dégagé',
  icon: 'sunny',
  windKmh: 12,
  day: true,
  observedAt: '2026-12-05T11:45:00Z',
  fetchedAt: '2026-12-05T11:50:00Z',
  stale: false,
};

class StubApi {
  calls: FilterState[] = [];
  nextWeather: () => Observable<Weather> = () => of(weather);
  weather() {
    return this.nextWeather();
  }
  next: () => Observable<DashboardOverview> = () => of(overview());
  nextSeries: () => Observable<Series> = () => of(series);
  overview(state: FilterState) {
    this.calls.push(state);
    return this.next();
  }
  series() {
    return this.nextSeries();
  }
  sensors() {
    return of([]);
  }
}

/** Laisse passer la lecture de config.json (promesse) puis le premier tic du minuteur. */
const settle = async () => {
  for (let i = 0; i < 3; i++) await new Promise((r) => setTimeout(r, 0));
};

describe('Dashboard', () => {
  let api: StubApi;
  let hidden = false;

  beforeEach(() => {
    hidden = false;
    Object.defineProperty(document, 'hidden', { configurable: true, get: () => hidden });
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false }));
    api = new StubApi();
    TestBed.configureTestingModule({
      imports: [Dashboard],
      providers: [
        provideRouter([]),
        { provide: DashboardApi, useValue: api },
        {
          provide: AuthService,
          useValue: { username: 'sup', hasAnyRole: () => true, logout() {} },
        },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => new FakeEventSource() },
      ],
    });
  });

  afterEach(() => vi.unstubAllGlobals());

  async function create() {
    const fixture = TestBed.createComponent(Dashboard);
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
    return fixture;
  }

  const q = (el: HTMLElement, id: string) => el.querySelector(`[data-testid="${id}"]`);

  /** Rend le tableau de bord pour un rôle donné (les tuiles restent, les liens interdits disparaissent). */
  async function createAs(role: string) {
    TestBed.overrideProvider(AuthService, {
      useValue: { username: role, hasAnyRole: (w: string[]) => w.includes(role), logout() {} },
    });
    return (await create()).nativeElement as HTMLElement;
  }

  it('administrateur : tuiles et raccourcis mènent vers Télémétrie, Actifs et Seuils', async () => {
    const el = await createAs('administrateur');
    expect(q(el, 'role-priorities')?.textContent).toContain('Sources de données accessibles');
    expect(q(el, 'kpi-flow')?.getAttribute('href')).toBe('/telemetry');
    expect(q(el, 'kpi-reservoirs')?.getAttribute('href')).toBe('/assets');
    expect(q(el, 'kpi-sensors')?.getAttribute('href')).toContain('/telemetry');
    expect(q(el, 'link-assets')).not.toBeNull();
    expect(q(el, 'link-thresholds')).not.toBeNull();
  });

  it('opérateur : Télémétrie reste un lien, Actifs et Seuils sont masqués', async () => {
    const el = await createAs('operateur');
    expect(q(el, 'role-priorities')?.textContent).toContain('Capteurs silencieux');
    expect(q(el, 'kpi-flow')?.getAttribute('href')).toBe('/telemetry');
    expect(q(el, 'kpi-reservoirs')?.hasAttribute('href')).toBe(false);
    expect(q(el, 'kpi-reservoirs')?.textContent).toContain('83%');
    expect(q(el, 'link-assets')).toBeNull();
    expect(q(el, 'link-thresholds')).toBeNull();
    expect(el.querySelector('a[href^="/assets"], a[href^="/thresholds"]')).toBeNull();
  });

  it('superviseur : priorités opérationnelles et accès aux interventions', async () => {
    const el = await createAs('superviseur');
    expect(q(el, 'role-priorities')?.textContent).toContain('Incidents non affectés');
    expect(q(el, 'role-priorities')?.querySelector('a[href="/interventions"]')).not.toBeNull();
  });

  it('technicien : aucun lien vers Télémétrie, Actifs ou Seuils, mais les indicateurs restent affichés', async () => {
    const el = await createAs('technicien');
    for (const id of ['kpi-flow', 'kpi-pressure', 'kpi-reservoirs', 'kpi-sensors']) {
      expect(q(el, id), id).not.toBeNull();
      expect(q(el, id)?.hasAttribute('href'), id).toBe(false);
    }
    expect(el.querySelector('a[href^="/telemetry"], a[href^="/assets"], a[href^="/thresholds"]')).toBeNull();
    // Les pages ouvertes à tous restent accessibles depuis le tableau de bord.
    expect(q(el, 'kpi-incidents')?.getAttribute('href')).toBe('/incidents?status=active');
    expect(q(el, 'kpi-quality')?.getAttribute('href')).toContain('/alerts');
  });

  it('affiche le chargement puis les KPI, les zones et les incidents du backend', async () => {
    const fixture = TestBed.createComponent(Dashboard);
    fixture.detectChanges();
    expect(q(fixture.nativeElement, 'loading')).not.toBeNull();
    await settle();
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(q(el, 'loading')).toBeNull();
    expect(q(el, 'kpi-incidents')?.textContent).toContain('3');
    expect(q(el, 'kpi-incidents')?.textContent).toContain('1');
    expect(q(el, 'kpi-mttr')?.textContent).toContain('1 h');
    expect(q(el, 'kpi-sensors')?.textContent).toContain('4');
    expect(el.querySelectorAll('[data-state]').length).toBe(2);
    const recent = q(el, 'recent-incident') as HTMLAnchorElement;
    expect(recent.getAttribute('href')).toBe('/incidents/9');
    expect(q(el, 'type-PUMP_FAULT')?.getAttribute('href')).toBe('/alerts?type=PUMP_FAULT');
    expect(q(el, 'kpi-incidents')?.getAttribute('href')).toBe('/incidents?status=active');
    expect(el.querySelector('svg[role="img"]')).not.toBeNull();
    // Style de la maquette, alimenté par les vraies données
    expect(el.textContent).toContain('Bonjour sup');
    expect(q(el, 'kpi-pressure')?.textContent).toContain('2,1');
    expect(q(el, 'kpi-flow')?.textContent).toContain('40');
    expect(q(el, 'donut-total')?.textContent).toContain('4');
    expect(q(el, 'network-map')).toBeNull();
    expect(el.textContent).toContain('État des zones');
    expect(el.querySelectorAll('[data-source]').length).toBe(4);
    // Météo, réservoirs et qualité de l'eau : valeurs du backend
    expect(q(el, 'weather')?.textContent).toContain('22°C • Ciel dégagé');
    expect(q(el, 'weather')?.textContent).toContain('Rabat');
    expect(q(el, 'kpi-reservoirs')?.textContent).toContain('83%');
    expect(q(el, 'kpi-reservoirs')?.textContent).toContain('833 m³');
    expect(q(el, 'kpi-quality')?.textContent).toContain('À surveiller');
    expect(q(el, 'kpi-quality')?.textContent).toContain('0,9 NTU');
    expect(q(el, 'kpi-quality')?.getAttribute('href')).toBe('/alerts?type=WATER_QUALITY');
    expect(q(el, 'kpi-anomalies')?.textContent).toContain('2');
    // Aucune donnée statique de l'ancienne maquette
    expect(el.textContent).not.toContain('Données simulées');
    expect(el.textContent).not.toContain('Kafka');
    fixture.destroy();
  });

  it('affiche une erreur réseau sans données puis réessaie', async () => {
    api.next = () => throwError(() => ({ status: 0 }));
    const fixture = await create();
    const el: HTMLElement = fixture.nativeElement;
    expect(q(el, 'error')?.textContent).toContain('injoignable');
    expect(q(el, 'kpi-incidents')).toBeNull();
    api.next = () => of(overview());
    (el.querySelector('[data-testid="error"] button') as HTMLButtonElement).click();
    await settle();
    fixture.detectChanges();
    expect(q(el, 'error')).toBeNull();
    expect(q(el, 'kpi-incidents')).not.toBeNull();
    fixture.destroy();
  });

  it('signale une source indisponible et affiche « — » à sa place', async () => {
    api.next = () =>
      of(
        overview({
          kpis: {
            ...overview().kpis,
            openIncidents: null,
            criticalIncidents: null,
            unassignedIncidents: null,
            meanResolutionSeconds: null,
          },
          incidents: null,
          sources: { ...overview().sources, incidents: { status: 'DOWN', message: 'HTTP 503' } },
        }),
      );
    const fixture = await create();
    const el: HTMLElement = fixture.nativeElement;
    expect(q(el, 'partial')?.textContent).toContain('incidents');
    expect(q(el, 'kpi-incidents')?.textContent).toContain('—');
    expect(q(el, 'kpi-mttr')?.textContent).toContain('—');
    expect(q(el, 'sources')?.textContent).toContain('Indisponible');
    expect(q(el, 'sources')?.textContent).toContain('HTTP 503');
    fixture.destroy();
  });

  it('affiche un état vide', async () => {
    api.next = () =>
      of(
        overview({
          zones: [],
          incidents: { ...overview().incidents!, total: 0, recent: [] },
          anomalies: { ...overview().anomalies!, total: 0, byType: {} },
        }),
      );
    const fixture = await create();
    expect(q(fixture.nativeElement, 'empty')).not.toBeNull();
    expect(q(fixture.nativeElement, 'recent-empty')).not.toBeNull();
    fixture.destroy();
  });

  it('recharge tous les widgets quand un filtre change', async () => {
    const fixture = await create();
    const el: HTMLElement = fixture.nativeElement;
    const before = api.calls.length;
    const zone = q(el, 'filter-zone') as HTMLSelectElement;
    zone.value = '2';
    zone.dispatchEvent(new Event('change'));
    (q(el, 'period-7j') as HTMLButtonElement).click();
    const severity = q(el, 'filter-severity') as HTMLSelectElement;
    severity.value = 'CRITICAL';
    severity.dispatchEvent(new Event('change'));
    await settle();
    fixture.detectChanges();
    expect(api.calls.length).toBeGreaterThan(before);
    expect(api.calls.at(-1)).toEqual({ zoneId: 2, type: null, severity: 'CRITICAL', period: '7j' });
    // Les liens emportent les filtres
    expect(q(el, 'kpi-incidents')?.getAttribute('href')).toBe(
      '/incidents?zoneId=2&priority=CRITICAL&status=active',
    );
    fixture.destroy();
  });

  it("suspend l'actualisation quand l'onglet est masqué et recharge au retour", async () => {
    const fixture = await create();
    const el: HTMLElement = fixture.nativeElement;
    hidden = true;
    document.dispatchEvent(new Event('visibilitychange'));
    fixture.detectChanges();
    expect(q(el, 'refresh-state')?.textContent).toContain('suspendue');
    const before = api.calls.length;
    hidden = false;
    document.dispatchEvent(new Event('visibilitychange'));
    await settle();
    fixture.detectChanges();
    expect(api.calls.length).toBe(before + 1);
    expect(q(el, 'refresh-state')?.textContent).toContain('toutes les 5 s');
    fixture.destroy();
  });

  it('affiche une erreur propre à la série sans masquer le reste', async () => {
    api.nextSeries = () => throwError(() => ({ status: 502 }));
    const fixture = await create();
    expect(q(fixture.nativeElement, 'series-error')).not.toBeNull();
    expect(q(fixture.nativeElement, 'kpi-incidents')).not.toBeNull();
    fixture.destroy();
  });

  it('masque proprement la météo, les réservoirs et la qualité quand ils manquent', async () => {
    api.nextWeather = () => throwError(() => ({ status: 503 }));
    api.next = () => of(overview({ waterQuality: null, reservoirs: null }));
    const fixture = await create();
    const el: HTMLElement = fixture.nativeElement;
    expect(q(el, 'weather')).toBeNull();
    expect(q(el, 'weather-off')?.textContent).toContain('Météo indisponible');
    expect(q(el, 'kpi-reservoirs')?.textContent).toContain('indisponible');
    expect(q(el, 'kpi-quality')?.textContent).toContain('Aucun capteur de qualité');
    expect(q(el, 'kpi-incidents')).not.toBeNull();
    fixture.destroy();
  });
});
