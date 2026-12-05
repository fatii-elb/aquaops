import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import {
  EMPTY,
  Observable,
  Subject,
  catchError,
  forkJoin,
  from,
  fromEvent,
  map,
  merge,
  of,
  startWith,
  switchMap,
  tap,
  timer,
} from 'rxjs';
import { loadAppConfig } from '../../core/app-config';
import { AppShell } from '../../core/layout/app-shell';
import { DashboardApi } from './data/dashboard-api';
import {
  SEVERITY_LABELS,
  STATUS_LABELS,
  TYPE_LABELS,
  ZONE_STATE_LABELS,
  bars,
  dayBars,
  formatCount,
  formatDuration,
  lineChart,
  typeLabel,
  CHART_H,
  CHART_W,
} from './data/dashboard-format';
import {
  DashboardOverview,
  FilterState,
  Period,
  Series,
  SeriesType,
  Severity,
  ZoneState,
} from './data/dashboard.model';
import { ZoneCards } from './zone-cards/zone-cards';

const SEVERITY_ORDER = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW'];

/**
 * Tableau de supervision (T-10). Toutes les données viennent de dashboard-service : aucune valeur en dur.
 * Actualisation automatique (dashboardRefreshSeconds de config.json), suspendue quand l'onglet est masqué ;
 * chaque changement de filtre recharge tous les widgets.
 */
@Component({
  selector: 'app-dashboard',
  imports: [AppShell, RouterLink, ZoneCards],
  templateUrl: './dashboard.html',
  host: { class: 'block' },
})
export class Dashboard {
  private readonly api = inject(DashboardApi);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly reload$ = new Subject<void>();

  protected readonly filters = signal<FilterState>({
    zoneId: null,
    type: null,
    severity: null,
    period: '24h',
  });
  protected readonly seriesType = signal<SeriesType>('PRESSURE');

  protected readonly overview = signal<DashboardOverview | null>(null);
  protected readonly series = signal<Series | null>(null);
  protected readonly seriesError = signal(false);
  /** Message d'erreur réseau du dernier chargement (les données précédentes restent affichées). */
  protected readonly error = signal<string | null>(null);
  protected readonly loading = signal(true);
  protected readonly refreshing = signal(false);
  protected readonly paused = signal(false);
  protected readonly refreshSeconds = signal(5);
  protected readonly lastUpdate = signal<Date | null>(null);
  /** Zones connues (gardées quand un filtre de zone réduit la réponse) : options du filtre. */
  protected readonly zoneOptions = signal<{ id: number; name: string }[]>([]);

  protected readonly periods: { key: Period; label: string }[] = [
    { key: '1h', label: '1 h' },
    { key: '24h', label: '24 h' },
    { key: '7j', label: '7 j' },
    { key: '30j', label: '30 j' },
  ];
  protected readonly typeOptions = Object.entries(TYPE_LABELS).map(([key, label]) => ({
    key,
    label,
  }));
  protected readonly severityOptions = SEVERITY_ORDER.map((key) => ({
    key: key as Severity,
    label: SEVERITY_LABELS[key],
  }));
  protected readonly seriesTypes: { key: SeriesType; label: string; unit: string }[] = [
    { key: 'PRESSURE', label: 'Pression', unit: 'bar' },
    { key: 'FLOW', label: 'Débit', unit: 'm³/h' },
    { key: 'LEVEL', label: 'Niveau', unit: 'm' },
  ];
  protected readonly chartW = CHART_W;
  protected readonly chartH = CHART_H;

  protected readonly kpis = computed(() => this.overview()?.kpis ?? null);
  protected readonly zones = computed(() => this.overview()?.zones ?? []);
  protected readonly recent = computed(() => this.overview()?.incidents?.recent ?? []);
  protected readonly priorityBars = computed(() =>
    bars(this.overview()?.incidents?.byPriority, SEVERITY_LABELS, SEVERITY_ORDER),
  );
  protected readonly statusBars = computed(() =>
    bars(this.overview()?.incidents?.byStatus, STATUS_LABELS, [
      'OPEN',
      'CONFIRMED',
      'ASSIGNED',
      'IN_PROGRESS',
      'RESOLVED',
      'CLOSED',
    ]),
  );
  protected readonly typeBars = computed(() =>
    bars(this.overview()?.anomalies?.byType, TYPE_LABELS),
  );
  protected readonly days = computed(() => {
    const o = this.overview();
    return dayBars(o?.incidents?.byDay, o?.anomalies?.byDay);
  });
  protected readonly dayMax = computed(() =>
    Math.max(1, ...this.days().map((d) => Math.max(d.incidents, d.anomalies))),
  );
  protected readonly chart = computed(() => {
    const s = this.series();
    return s ? lineChart(s.points, s.from, s.to) : null;
  });
  protected readonly seriesUnit = computed(
    () => this.seriesTypes.find((t) => t.key === this.seriesType())?.unit ?? '',
  );
  protected readonly downSources = computed(() =>
    Object.entries(this.overview()?.sources ?? {})
      .filter(([, s]) => s.status === 'DOWN')
      .map(([name]) => SOURCE_LABELS[name] ?? name),
  );
  protected readonly filtersActive = computed(() => {
    const f = this.filters();
    return f.zoneId !== null || f.type !== null || f.severity !== null;
  });
  protected readonly empty = computed(() => {
    const o = this.overview();
    return (
      !!o &&
      o.zones.length === 0 &&
      (o.incidents?.total ?? 0) === 0 &&
      (o.anomalies?.total ?? 0) === 0
    );
  });

  protected readonly fmt = { count: formatCount, duration: formatDuration, type: typeLabel };
  protected readonly severityLabels = SEVERITY_LABELS;
  protected readonly statusLabels = STATUS_LABELS;
  protected readonly zoneStateLabels = ZONE_STATE_LABELS;

  constructor() {
    from(loadAppConfig())
      .pipe(
        switchMap((config) => {
          const seconds = config.dashboardRefreshSeconds ?? 5;
          this.refreshSeconds.set(seconds);
          const period = seconds * 1000;
          const visible$ =
            typeof document === 'undefined'
              ? of(true)
              : fromEvent(document, 'visibilitychange').pipe(
                  map(() => !document.hidden),
                  startWith(!document.hidden),
                );
          // Onglet masqué : plus aucune requête ; au retour, rechargement immédiat puis reprise du rythme.
          const ticks$ = visible$.pipe(
            tap((visible) => this.paused.set(!visible)),
            switchMap((visible) => (visible ? timer(0, period) : EMPTY)),
          );
          return merge(ticks$, this.reload$);
        }),
        switchMap(() => this.load()),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe();
  }

  /** Recharge tout de suite (bouton « Rafraîchir », changement de filtre, réessai après erreur). */
  refresh(): void {
    this.reload$.next();
  }

  setPeriod(period: Period): void {
    this.update({ period });
  }

  setZone(value: string): void {
    this.update({ zoneId: value === '' ? null : Number(value) });
  }

  setType(value: string): void {
    this.update({ type: value === '' ? null : value });
  }

  setSeverity(value: string): void {
    this.update({ severity: value === '' ? null : (value as Severity) });
  }

  setSeriesType(type: SeriesType): void {
    this.seriesType.set(type);
    this.refresh();
  }

  resetFilters(): void {
    this.filters.set({ zoneId: null, type: null, severity: null, period: this.filters().period });
    this.refresh();
  }

  /** Paramètres de navigation vers les pages associées, avec les filtres courants. */
  protected incidentsQuery(
    extra: Record<string, string | number | null> = {},
  ): Record<string, string | number> {
    const f = this.filters();
    return clean({ zoneId: f.zoneId, type: f.type, priority: f.severity, ...extra });
  }

  protected alertsQuery(
    extra: Record<string, string | number | null> = {},
  ): Record<string, string | number> {
    const f = this.filters();
    return clean({ zoneId: f.zoneId, type: f.type, severity: f.severity, ...extra });
  }

  protected openZone(zoneId: number): void {
    void this.router.navigate(['/incidents'], {
      queryParams: this.incidentsQuery({ zoneId, status: 'active' }),
    });
  }

  /** Nom de la zone (connu par les cartes), sinon « Zone n ». */
  protected zoneName(id: number): string {
    return this.zoneOptions().find((z) => z.id === id)?.name ?? `Zone ${id}`;
  }

  protected zoneCount(state: ZoneState): number | null {
    const z = this.kpis()?.zonesByState;
    return z ? (z[state] ?? 0) : null;
  }

  protected time(iso: string | null | undefined): string {
    return iso
      ? new Date(iso).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' })
      : '—';
  }

  protected dateTime(iso: string): string {
    return new Date(iso).toLocaleString('fr-FR', {
      day: '2-digit',
      month: 'short',
      hour: '2-digit',
      minute: '2-digit',
    });
  }

  protected dayLabel(day: string): string {
    return new Date(`${day}T00:00:00Z`).toLocaleDateString('fr-FR', {
      day: '2-digit',
      month: '2-digit',
      timeZone: 'UTC',
    });
  }

  protected priorityClass(p: string): string {
    return (
      {
        CRITICAL: 'bg-error text-on-error',
        HIGH: 'bg-amber-500 text-surface-container-lowest',
        MEDIUM: 'bg-secondary-container text-on-secondary-container',
        LOW: 'bg-surface-container-high text-on-surface',
      }[p] ?? 'bg-surface-container-high text-on-surface'
    );
  }

  private update(patch: Partial<FilterState>): void {
    this.filters.set({ ...this.filters(), ...patch });
    this.refresh();
  }

  private load(): Observable<unknown> {
    const filters = this.filters();
    this.refreshing.set(true);
    const now = new Date();
    return forkJoin({
      overview: this.api.overview(filters, now),
      series: this.api.series(this.seriesType(), filters, now).pipe(catchError(() => of(null))),
    }).pipe(
      tap(({ overview, series }) => {
        this.overview.set(overview);
        this.series.set(series);
        this.seriesError.set(series === null);
        this.error.set(null);
        this.lastUpdate.set(new Date());
        if (filters.zoneId === null) {
          this.zoneOptions.set(overview.zones.map((z) => ({ id: z.id, name: z.name })));
        }
      }),
      catchError((err: { status?: number }) => {
        this.error.set(
          err?.status === 0 || err?.status === undefined
            ? 'Service du tableau de bord injoignable.'
            : err.status === 502
              ? 'Aucun service de données ne répond.'
              : `Erreur ${err.status} lors du chargement.`,
        );
        return EMPTY;
      }),
      tap({
        finalize: () => {
          this.refreshing.set(false);
          this.loading.set(false);
        },
      }),
    );
  }
}

const SOURCE_LABELS: Record<string, string> = {
  assets: 'actifs',
  incidents: 'incidents',
  detection: 'anomalies',
  telemetry: 'télémétrie',
};

function clean(
  values: Record<string, string | number | null | undefined>,
): Record<string, string | number> {
  const out: Record<string, string | number> = {};
  for (const [k, v] of Object.entries(values)) {
    if (v !== null && v !== undefined && v !== '') out[k] = v;
  }
  return out;
}
