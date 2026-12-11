import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { interval } from 'rxjs';
import { AppShell } from '../../core/layout/app-shell';
import { SEVERITY_LABELS } from '../../shared/badges/badge-labels';
import { Pagination } from '../../shared/pagination/pagination';
import { StateBlock } from '../../shared/state-block/state-block';
import { ZoneNames } from '../incidents/zone-names';
import { NotificationCenterStore } from './notification-center.store';
import { NotificationDetail } from './notification-detail/notification-detail';
import { NotificationList } from './notification-list/notification-list';
import { MessageComposer } from './message-composer';
import {
  CATEGORY_LABELS,
  CategoryKey,
  NO_FILTERS,
  NotificationFilters,
  Period,
  ReadTab,
  SeverityFilter,
} from './notification.model';
import { groupByDay, hasActiveFilters } from './notification.rules';

interface Chip {
  key: string;
  label: string;
}

const PERIOD_LABELS: Record<Period, string> = { all: 'Toute la période', today: "Aujourd'hui", '7d': '7 derniers jours', '30d': '30 derniers jours' };

/**
 * Centre de notifications : en-tête opérationnel, indicateurs, filtres et vue maître-détail.
 * Lit uniquement le store partagé (même état que la cloche) ; ne parle jamais directement à une API.
 * Filtres, tri et pagination sont appliqués par le service (T-11).
 */
@Component({
  selector: 'app-notifications-page',
  imports: [AppShell, StateBlock, Pagination, NotificationList, NotificationDetail, MessageComposer],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './notifications-page.html',
})
export class NotificationsPage implements OnInit {
  protected store = inject(NotificationCenterStore);
  private zones = inject(ZoneNames);
  private route = inject(ActivatedRoute);
  private host = inject(ElementRef<HTMLElement>);
  private destroyRef = inject(DestroyRef);

  protected readonly categories = (Object.entries(CATEGORY_LABELS) as Array<[CategoryKey, string]>).filter(([k]) => k !== 'OTHER');
  protected readonly periods = Object.entries(PERIOD_LABELS) as Array<[Period, string]>;
  protected readonly severities = Object.entries(SEVERITY_LABELS).reverse() as Array<[SeverityFilter, string]>;
  protected readonly severityLabels: Record<string, string> = { ...SEVERITY_LABELS, unknown: 'Non précisée' };
  protected readonly pageSizes = [10, 20, 50];

  protected readonly filters = signal<NotificationFilters>(NO_FILTERS);
  protected readonly page = signal(0);
  protected readonly pageSize = signal(20);
  protected readonly selectedKey = signal<string | null>(null);
  protected readonly now = signal(Date.now());

  protected readonly zoneName = (id: number): string => this.zones.name(id);

  protected readonly total = computed(() => this.store.totalElements());
  protected readonly groups = computed(() => groupByDay(this.store.items(), this.now(), this.filters().order));
  protected readonly active = computed(() => hasActiveFilters(this.filters()));

  protected readonly selected = computed(() => {
    const key = this.selectedKey();
    if (key === null) {
      return null;
    }
    const opened = this.store.opened();
    return opened?.key === key ? opened : (this.store.items().find((n) => n.key === key) ?? null);
  });
  protected readonly related = computed(() => this.store.related());

  /** Zones du service des actifs, pour le filtre. */
  protected readonly zoneOptions = computed(() =>
    this.zones
      .zones()
      .map((z) => ({ id: z.id, name: z.name }))
      .sort((a, b) => a.id - b.id),
  );

  protected readonly chips = computed<Chip[]>(() => {
    const f = this.filters();
    const chips: Chip[] = [];
    if (f.query.trim()) chips.push({ key: 'query', label: `Recherche : ${f.query.trim()}` });
    if (f.tab !== 'all') chips.push({ key: 'tab', label: f.tab === 'unread' ? 'Non lues' : 'Lues' });
    if (f.category) chips.push({ key: 'category', label: CATEGORY_LABELS[f.category] });
    if (f.severity) chips.push({ key: 'severity', label: `Criticité : ${this.severityLabels[f.severity]}` });
    if (f.zoneId !== null) chips.push({ key: 'zone', label: this.zoneName(f.zoneId) });
    if (f.period !== 'all') chips.push({ key: 'period', label: PERIOD_LABELS[f.period] });
    return chips;
  });

  ngOnInit(): void {
    this.zones.load();
    this.reload();
    // Horodatages relatifs : mis à jour toutes les 30 s sans recharger les données.
    interval(30_000).pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.now.set(Date.now()));
    // Ouverture depuis la cloche : /notifications?n=<identifiant>
    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      const key = params.get('n');
      if (key) {
        this.select(key);
      }
    });
  }

  /* ---- filtres ---- */

  /** Envoie filtres et page au store, qui interroge le service. */
  private reload(): void {
    this.store.query(this.filters(), this.page(), this.pageSize());
  }

  private patch(patch: Partial<NotificationFilters>): void {
    this.filters.update((f) => ({ ...f, ...patch }));
    this.page.set(0);
    this.reload();
  }

  protected setQuery(value: string): void {
    this.patch({ query: value });
  }

  protected setTab(tab: ReadTab): void {
    this.patch({ tab });
  }

  protected setCategory(value: string): void {
    this.patch({ category: value === '' ? null : (value as CategoryKey) });
  }

  protected setSeverity(value: string): void {
    this.patch({ severity: value === '' ? null : (value as SeverityFilter) });
  }

  protected setZone(value: string): void {
    this.patch({ zoneId: value === '' ? null : Number(value) });
  }

  protected setPeriod(value: string): void {
    this.patch({ period: value as Period });
  }

  protected toggleOrder(): void {
    this.patch({ order: this.filters().order === 'desc' ? 'asc' : 'desc' });
  }

  protected resetFilters(): void {
    this.filters.update((f) => ({ ...NO_FILTERS, order: f.order }));
    this.page.set(0);
    this.reload();
  }

  protected removeChip(key: string): void {
    const patch: Record<string, Partial<NotificationFilters>> = {
      query: { query: '' },
      tab: { tab: 'all' },
      category: { category: null },
      severity: { severity: null },
      zone: { zoneId: null },
      period: { period: 'all' },
    };
    this.patch(patch[key] ?? {});
  }

  /** Clic sur une carte d'indicateur : applique le filtre correspondant. */
  protected applyKpi(kind: 'total' | 'unread' | 'critical' | 'read'): void {
    this.filters.set({ ...NO_FILTERS, order: this.filters().order, tab: kind === 'unread' ? 'unread' : kind === 'read' ? 'read' : 'all', severity: kind === 'critical' ? 'CRITICAL' : null });
    this.page.set(0);
    this.reload();
  }

  /* ---- sélection et lecture ---- */

  protected select(key: string): void {
    this.selectedKey.set(key);
    const id = Number(key);
    if (Number.isInteger(id) && id > 0) {
      // Détail complet (événement d'origine) et historique de l'incident lié.
      this.store.open(id);
    }
  }

  protected closeDetail(): void {
    this.selectedKey.set(null);
  }

  protected toggleRead(key: string): void {
    const item = this.store.items().find((n) => n.key === key) ?? (this.selected()?.key === key ? this.selected() : null) ?? this.related().find((n) => n.key === key);
    if (item) {
      this.store.setRead(key, !item.read);
    }
  }

  /** Navigation au clavier dans la liste (flèches, début, fin). */
  protected move(direction: number | 'first' | 'last'): void {
    // Ordre d'affichage : celui des groupes, pas celui du tableau trié.
    const flat = this.groups().flatMap((g) => g.items);
    if (flat.length === 0) {
      return;
    }
    const current = flat.findIndex((n) => n.key === this.selectedKey());
    const next =
      direction === 'first'
        ? 0
        : direction === 'last'
          ? flat.length - 1
          : Math.min(flat.length - 1, Math.max(0, (current < 0 ? (direction > 0 ? -1 : flat.length) : current) + direction));
    const target = flat[next];
    this.select(target.key);
    queueMicrotask(() => this.focusItem(target.key));
  }

  private focusItem(key: string): void {
    const buttons = (this.host.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('[data-testid="notification-item"]');
    Array.from(buttons).find((b) => b.dataset['key'] === key)?.focus();
  }

  protected setPage(page: number): void {
    this.page.set(page);
    this.reload();
  }

  protected setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
    this.reload();
  }

  protected time(date: Date): string {
    return date.toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
  }
}
