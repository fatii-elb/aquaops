import { Component, DestroyRef, OnDestroy, OnInit, computed, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { AppShell } from '../../../core/layout/app-shell';
import { AuthService } from '../../../core/auth.service';
import { NotificationStream } from '../../../core/notification-stream';
import { IncidentApi } from '../incident-api';
import { IncidentCreate } from '../incident-create/incident-create';
import { IncidentPanel } from '../incident-panel/incident-panel';
import { PRIORITIES, STAGES, formatDuration, incidentCode, priorityClass, priorityLabel, sortIncidents, statusClass, statusLabel, timeAgo, typeLabel } from '../incident-rules';
import { Incident, IncidentStats, IncidentStatus, Priority } from '../incident.model';
import { ZoneNames } from '../zone-names';

/**
 * Centre de gestion des incidents : barre de pipeline, liste filtrable à gauche, incident choisi à droite.
 * La liste se rafraîchit toutes les 5 s et dès qu'une notification arrive.
 */
@Component({
  selector: 'app-incident-center',
  imports: [AppShell, IncidentPanel, IncidentCreate],
  templateUrl: './incident-center.html',
})
export class IncidentCenter implements OnInit, OnDestroy {
  private api = inject(IncidentApi);
  private auth = inject(AuthService);
  protected readonly canCreate = this.auth.hasAnyRole(['administrateur', 'superviseur', 'operateur']);
  private stream = inject(NotificationStream);
  private route = inject(ActivatedRoute);
  protected zones = inject(ZoneNames);

  protected readonly stages = STAGES;
  protected readonly priorities = PRIORITIES;

  protected readonly incidents = signal<Incident[]>([]);
  protected readonly loaded = signal(false);
  protected readonly error = signal(false);
  protected readonly statusFilter = signal<IncidentStatus | ''>('');
  protected readonly scopeFilter = signal<'all' | 'active' | 'resolved'>('all');
  protected readonly typeFilter = signal('');
  protected readonly priorityFilter = signal<Priority | ''>('');
  protected readonly query = signal('');
  protected readonly showCreate = signal(false);
  /** Indicateurs du serveur (GET /api/incidents/stats) ; nul tant qu'ils ne sont pas arrivés. */
  protected readonly stats = signal<IncidentStats | null>(null);
  protected readonly unassignedOnly = signal(false);
  protected readonly zoneFilter = signal<number | null>(null);
  protected readonly now = signal(Date.now());

  /** Incident choisi à la main ou par l'adresse /incidents/:id ; sinon le premier de la liste. */
  private readonly picked = signal<number | null>(null);
  private readonly routeId = toSignal(this.route.paramMap, { initialValue: this.route.snapshot?.paramMap ?? null });

  protected readonly rows = computed(() => {
    const status = this.statusFilter();
    const scope = this.scopeFilter();
    const type = this.typeFilter();
    const priority = this.priorityFilter();
    const q = this.query().trim().toLowerCase();
    const unassigned = this.unassignedOnly();
    const zone = this.zoneFilter();
    const filtered = this.incidents().filter((i) => {
      const resolved = i.status === 'RESOLVED' || i.status === 'CLOSED';
      if ((scope === 'active' && resolved) || (scope === 'resolved' && !resolved)) return false;
      if (type && i.type !== type) return false;
      if (status && i.status !== status) {
        return false;
      }
      if (priority && i.priority !== priority) {
        return false;
      }
      if (unassigned && i.assignee) {
        return false;
      }
      if (zone !== null && i.zoneId !== zone) {
        return false;
      }
      if (!q) {
        return true;
      }
      const text = [incidentCode(i), typeLabel(i.type), i.type, i.description ?? '', i.assignee ?? '', this.zones.name(i.zoneId), i.sensorId ?? '']
        .join(' ')
        .toLowerCase();
      return text.includes(q);
    });
    return sortIncidents(filtered);
  });

  protected readonly selected = computed<number | null>(() => {
    const rows = this.rows();
    const wanted = this.picked();
    if (wanted !== null && this.incidents().some((i) => i.id === wanted)) {
      return wanted;
    }
    return rows[0]?.id ?? null;
  });

  protected readonly total = computed(() => this.incidents().length);
  protected readonly activeCount = computed(() => this.incidents().filter((i) => i.status !== 'CLOSED' && i.status !== 'RESOLVED').length);
  protected readonly stageCounts = computed(() => {
    const counts: Partial<Record<string, number>> = {};
    this.incidents().forEach((i) => (counts[i.status] = (counts[i.status] ?? 0) + 1));
    return counts;
  });
  protected readonly priorityCounts = computed(() => {
    const counts: Partial<Record<string, number>> = {};
    this.incidents().forEach((i) => (counts[i.priority] = (counts[i.priority] ?? 0) + 1));
    return counts;
  });

  private timer: ReturnType<typeof setInterval> | undefined;
  private lastTick = this.stream.tick();

  constructor() {
    // Les raccourcis du dashboard et des notifications appliquent réellement les filtres.
    const destroyRef = inject(DestroyRef);
    this.route.queryParamMap?.pipe(takeUntilDestroyed(destroyRef)).subscribe(params => {
      const status = params.get('status');
      const priority = params.get('priority');
      const zone = Number(params.get('zoneId'));
      this.scopeFilter.set(status === 'active' || status === 'resolved' ? status : 'all');
      this.statusFilter.set(STAGES.some(stage => stage.status === status) ? status as IncidentStatus : '');
      this.priorityFilter.set(PRIORITIES.some(p => p === priority) ? priority as Priority : '');
      this.unassignedOnly.set(params.get('unassigned') === 'true');
      this.zoneFilter.set(Number.isInteger(zone) && zone > 0 ? zone : null);
      this.typeFilter.set(params.get('type') ?? '');
      this.picked.set(null);
    });
    // Adresse /incidents/:id : on choisit cet incident.
    effect(() => {
      const id = Number(this.routeId()?.get('id'));
      if (Number.isInteger(id) && id > 0) {
        this.picked.set(id);
      }
    });
    // Une notification arrive : on recharge la liste tout de suite.
    effect(() => {
      const tick = this.stream.tick();
      if (tick !== this.lastTick) {
        this.lastTick = tick;
        this.load();
      }
    });
  }

  ngOnInit(): void {
    this.zones.load();
    this.load();
    this.timer = setInterval(() => this.load(), 5000);
  }

  ngOnDestroy(): void {
    clearInterval(this.timer);
  }

  protected load(): void {
    this.loadStats();
    this.api.list().subscribe({
      next: (list) => {
        this.incidents.set(list);
        this.loaded.set(true);
        this.error.set(false);
        this.now.set(Date.now());
      },
      error: () => this.error.set(true),
    });
  }

  private loadStats(): void {
    this.api.stats().subscribe({
      next: (s) => this.stats.set(s && typeof s.total === 'number' ? s : null),
      error: () => this.stats.set(null),
    });
  }

  /** Zones présentes dans la liste, pour le filtre de zone. */
  protected readonly zoneOptions = computed(() => [...new Set(this.incidents().map((i) => i.zoneId))].sort((x, y) => x - y));

  protected clearShortcutFilters(): void {
    this.scopeFilter.set('all');
    this.typeFilter.set('');
    this.statusFilter.set('');
    this.priorityFilter.set('');
    this.zoneFilter.set(null);
    this.unassignedOnly.set(false);
    this.query.set('');
    this.picked.set(null);
  }

  protected toggleUnassigned(): void {
    this.unassignedOnly.set(!this.unassignedOnly());
  }

  protected setZone(value: string): void {
    this.zoneFilter.set(value === '' ? null : Number(value));
  }

  protected select(id: number): void {
    this.picked.set(id);
  }

  /** Cliquer deux fois sur la même étape retire le filtre. */
  protected toggleStatus(status: IncidentStatus): void {
    this.statusFilter.set(this.statusFilter() === status ? '' : status);
  }

  protected setPriority(priority: Priority | ''): void {
    this.priorityFilter.set(priority);
  }

  protected onCreated(incident: Incident): void {
    this.showCreate.set(false);
    this.picked.set(incident.id);
    this.load();
  }

  protected percent(count: number | undefined): number {
    const total = this.total();
    return total === 0 || !count ? 0 : Math.round((count / total) * 100);
  }

  protected age(iso: string): string {
    return timeAgo(iso, this.now());
  }

  protected readonly formatDuration = formatDuration;
  protected readonly code = incidentCode;
  protected readonly statusLabel = statusLabel;
  protected readonly statusClass = statusClass;
  protected readonly priorityLabel = priorityLabel;
  protected readonly priorityClass = priorityClass;
  protected readonly typeLabel = typeLabel;
}
