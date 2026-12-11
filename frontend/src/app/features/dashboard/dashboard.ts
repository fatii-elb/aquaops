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
import { AuthService } from '../../core/auth.service';
import { CanAccessDirective } from '../../core/can-access.directive';
import { PageKey, canAccessPage } from '../../core/permissions';
import { AppShell } from '../../core/layout/app-shell';
import { DashboardApi } from './data/dashboard-api';
import {
  SEVERITY_LABELS,
  STATUS_LABELS,
  TYPE_LABELS,
  ZONE_STATE_LABELS,
  bars,
  dayBars,
  donut,
  dualChart,
  formatCount,
  formatDuration,
  initials,
  mean,
  networkLayout,
  sparkline,
  sum,
  typeLabel,
  DONUT_C,
  DUAL_H,
  DUAL_W,
  MAP_H,
  MAP_W,
} from './data/dashboard-format';
import {
  DashboardOverview,
  FilterState,
  Period,
  Series,
  Severity,
  Weather,
  ZoneState,
  ZoneStatus,
} from './data/dashboard.model';
import { ZoneCards } from './zone-cards/zone-cards';

const SEVERITY_ORDER = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW'];

const STATE_RANK: Record<ZoneState, number> = { CRITIQUE: 3, ALERTE: 2, INCONNU: 1, NORMAL: 0 };

/**
 * Tableau de supervision (T-10), au style de la maquette d'origine (bandeau d'accueil, tuiles avec mini-courbes,
 * schéma du réseau, donut des anomalies). Toutes les données viennent de dashboard-service : aucune valeur en dur.
 * Les widgets de la maquette sans source réelle (météo, qualité de l'eau, état Kafka/K3s) sont remplacés par des
 * informations réelles : santé des sources du tableau de bord, capteurs actifs, zones par état.
 * Actualisation automatique (dashboardRefreshSeconds de config.json), suspendue quand l'onglet est masqué ;
 * chaque changement de filtre recharge tous les widgets.
 */
@Component({
  selector: 'app-dashboard',
  imports: [AppShell, RouterLink, ZoneCards, CanAccessDirective],
  templateUrl: './dashboard.html',
  host: { class: 'block' },
})
export class Dashboard {
  private readonly api = inject(DashboardApi);
  private readonly router = inject(Router);
  private readonly auth = inject(AuthService);
  protected readonly userName = this.auth.username || 'Utilisateur';
  protected readonly profile = this.auth.hasAnyRole(['administrateur']) ? 'admin'
    : this.auth.hasAnyRole(['superviseur']) ? 'supervisor'
    : this.auth.hasAnyRole(['operateur']) ? 'operator' : 'other';
  protected readonly dashboardTitle = this.profile === 'admin' ? 'Administration de la plateforme'
    : this.profile === 'supervisor' ? 'Pilotage opérationnel' : 'Centre de contrôle';

  /** Lien vers une page si le rôle peut l'ouvrir, sinon null : la tuile reste affichée mais n'est plus un lien. */
  protected linkIfAllowed(page: PageKey, link: string): string | null {
    return canAccessPage(page, (roles) => this.auth.hasAnyRole(roles)) ? link : null;
  }
  private readonly destroyRef = inject(DestroyRef);
  private readonly reload$ = new Subject<void>();

  protected readonly filters = signal<FilterState>({
    zoneId: null,
    type: null,
    severity: null,
    period: '24h',
  });
  protected readonly overview = signal<DashboardOverview | null>(null);
  /** Séries de débit et de pression (null : télémétrie indisponible pour cette série). */
  protected readonly flowSeries = signal<Series | null>(null);
  protected readonly pressureSeries = signal<Series | null>(null);
  protected readonly seriesError = signal(false);
  /** Météo (null : indisponible). */
  protected readonly weather = signal<Weather | null>(null);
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
  protected readonly dualW = DUAL_W;
  protected readonly dualH = DUAL_H;
  protected readonly mapW = MAP_W;
  protected readonly mapH = MAP_H;
  protected readonly donutC = DONUT_C;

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
  protected readonly days = computed(() => {
    const o = this.overview();
    return dayBars(o?.incidents?.byDay, o?.anomalies?.byDay);
  });
  protected readonly dayMax = computed(() =>
    Math.max(1, ...this.days().map((d) => Math.max(d.incidents, d.anomalies))),
  );
  protected readonly chart = computed(() => {
    const f = this.flowSeries();
    const p = this.pressureSeries();
    const ref = f ?? p;
    return ref ? dualChart(f?.points, p?.points, ref.from, ref.to) : null;
  });
  protected readonly chartRange = computed(() => {
    const ref = this.flowSeries() ?? this.pressureSeries();
    return ref ? { from: ref.from, to: ref.to, step: ref.stepSeconds } : null;
  });
  protected readonly flowSpark = computed(() => sparkline(this.flowSeries()?.points));
  protected readonly pressureSpark = computed(() => sparkline(this.pressureSeries()?.points));
  /** Débit total : somme des derniers débits connus par zone. */
  protected readonly totalFlow = computed(() => sum(this.zones().map((z) => z.flowM3h)));
  /** Pression moyenne : moyenne des dernières pressions connues par zone. */
  protected readonly avgPressure = computed(() => mean(this.zones().map((z) => z.pressureBar)));
  /** Évolution du débit sur la période : premier et dernier point de la série. */
  protected readonly flowTrend = computed(() => trend(this.flowSeries()));
  protected readonly pressureState = computed(() => {
    const zones = this.zones().filter((z) => z.pressureBar !== null);
    if (zones.length === 0) return null;
    const worst = Math.max(...zones.map((z) => STATE_RANK[z.state] ?? 0));
    return worst >= 2 ? 'Hors plage' : 'Nominal';
  });
  protected readonly sensorRatio = computed(() => {
    const k = this.kpis();
    return k?.totalSensors ? Math.round(((k.activeSensors ?? 0) / k.totalSensors) * 100) : 0;
  });
  protected readonly reservoirs = computed(() => this.overview()?.reservoirs ?? null);
  protected readonly quality = computed(() => this.overview()?.waterQuality ?? null);
  protected readonly qualityLabels: Record<string, string> = {
    PH: 'pH',
    TURBIDITY: 'turbidité',
    CHLORINE: 'chlore',
  };
  protected readonly anomalyDonut = computed(() =>
    donut(this.overview()?.anomalies?.byType, TYPE_LABELS),
  );
  protected readonly network = computed(() => networkLayout(this.zones()));
  /** Zone la plus dégradée (affichée en bulle sur le schéma), si elle n'est pas normale. */
  protected readonly focusZone = computed<ZoneStatus | null>(() => {
    const sorted = [...this.zones()].sort(
      (a, b) =>
        (STATE_RANK[b.state] ?? 0) - (STATE_RANK[a.state] ?? 0) ||
        b.criticalIncidents - a.criticalIncidents ||
        b.openIncidents - a.openIncidents,
    );
    return sorted[0] && STATE_RANK[sorted[0].state] >= 2 ? sorted[0] : null;
  });
  protected readonly focusNode = computed(() => {
    const z = this.focusZone();
    return z ? (this.network().nodes.find((n) => n.zone.id === z.id) ?? null) : null;
  });
  protected readonly sourceList = computed(() =>
    Object.entries(this.overview()?.sources ?? {}).map(([key, s]) => ({
      key,
      ...(SOURCES[key] ?? { label: key, detail: '', icon: 'dns' }),
      up: s.status === 'UP',
      message: s.message,
    })),
  );
  protected readonly sourcesUp = computed(() => this.sourceList().filter((s) => s.up).length);
  protected readonly allSourcesUp = computed(
    () => this.sourceList().length > 0 && this.sourcesUp() === this.sourceList().length,
  );
  /** Indicateur « en direct » : dernières données reçues, actualisation active et sans erreur. */
  protected readonly live = computed(() => !!this.lastUpdate() && !this.paused() && !this.error());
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

  protected readonly fmt = {
    count: formatCount,
    duration: formatDuration,
    type: typeLabel,
    initials,
    /** Volume : 15,5k m³ au-delà de 10 000, sinon arrondi au m³. */
    volume: (v: number | null | undefined) =>
      v === null || v === undefined
        ? '—'
        : v >= 10_000
          ? `${(v / 1000).toLocaleString('fr-FR', { maximumFractionDigits: 1 })}k m³`
          : `${Math.round(v).toLocaleString('fr-FR')} m³`,
    num: (v: number | null | undefined, digits = 1) =>
      v === null || v === undefined
        ? '—'
        : v.toLocaleString('fr-FR', { maximumFractionDigits: digits }),
  };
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

  protected zoneColor(state: ZoneState): string {
    return (
      { NORMAL: '#006947', ALERTE: '#f59e0b', CRITIQUE: '#ba1a1a' }[state as string] ?? '#727783'
    );
  }

  protected zoneNodeClass(state: ZoneState): string {
    return (
      {
        NORMAL: 'bg-primary text-on-primary ring-primary-fixed',
        ALERTE: 'bg-amber-500 text-surface-container-lowest ring-amber-200',
        CRITIQUE: 'bg-error text-on-error ring-error-container animate-pulse',
      }[state as string] ?? 'bg-secondary text-surface-container-lowest ring-surface-container-high'
    );
  }

  /** Style d'une ligne « incident récent » selon sa priorité (fond, pastille, icône). */
  protected incidentTone(p: string): { card: string; icon: string; symbol: string; time: string } {
    return (
      {
        CRITICAL: {
          card: 'bg-error-container/30 hover:bg-error-container/45',
          icon: 'bg-error text-on-error',
          symbol: 'error',
          time: 'text-error',
        },
        HIGH: {
          card: 'bg-amber-500/10 hover:bg-amber-500/15',
          icon: 'bg-amber-500 text-surface-container-lowest',
          symbol: 'warning',
          time: 'text-amber-700',
        },
      }[p] ?? {
        card: 'bg-surface-container-low/70 hover:bg-surface-container-low',
        icon: 'bg-primary-fixed text-primary',
        symbol: 'info',
        time: 'text-secondary',
      }
    );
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
      flow: this.api.series('FLOW', filters, now).pipe(catchError(() => of(null))),
      pressure: this.api.series('PRESSURE', filters, now).pipe(catchError(() => of(null))),
      weather: this.api.weather().pipe(catchError(() => of(null))),
    }).pipe(
      tap(({ overview, flow, pressure, weather }) => {
        this.weather.set(weather);
        this.overview.set(overview);
        this.flowSeries.set(flow);
        this.pressureSeries.set(pressure);
        this.seriesError.set(flow === null && pressure === null);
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

/** Sources lues par dashboard-service, telles qu'affichées dans « Santé des services ». */
const SOURCES: Record<string, { label: string; detail: string; icon: string }> = {
  assets: { label: 'Réseau & actifs', detail: 'assets-service • zones et capteurs', icon: 'hub' },
  incidents: {
    label: 'Incidents',
    detail: 'incidents-service • tickets et affectations',
    icon: 'emergency',
  },
  detection: { label: 'Détection', detail: 'detection-service • moteur de règles', icon: 'rule' },
  telemetry: {
    label: 'Télémétrie',
    detail: 'telemetry-service • séries temporelles',
    icon: 'sensors',
  },
};

/** Variation en % entre le premier et le dernier point d'une série (null si incalculable). */
function trend(s: Series | null): number | null {
  const pts = s?.points ?? [];
  if (pts.length < 2 || pts[0].avg === 0) return null;
  return Math.round(((pts[pts.length - 1].avg - pts[0].avg) / Math.abs(pts[0].avg)) * 1000) / 10;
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
