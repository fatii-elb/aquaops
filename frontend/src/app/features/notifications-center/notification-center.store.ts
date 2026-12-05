import { DestroyRef, Injectable, Injector, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, Subject, catchError, debounceTime, forkJoin, map, of, switchMap, tap } from 'rxjs';
import { NotificationStream } from '../../core/notification-stream';
import { HttpErrorInfo, describeHttpError } from '../../shared/http-errors';
import { NotificationApi } from './notification-api';
import { EMPTY_COUNTS, NO_FILTERS, NotificationCounts, NotificationFilters, NotificationItem } from './notification.model';
import { matchesFilters, toItem, toQueryParams } from './notification.rules';

interface ListRequest {
  filters: NotificationFilters;
  page: number;
  size: number;
}

const RECENT_SIZE = 5;

/**
 * État partagé des notifications : la page, la cloche de l'en-tête et les compteurs lisent le même store.
 * - Les données viennent du service (T-11) : liste filtrée et paginée côté serveur, résumé pour les indicateurs,
 *   état de lecture par utilisateur.
 * - Une notification reçue en direct met à jour la cloche, les compteurs et, si elle correspond aux filtres de la
 *   première page, la liste affichée, sans rechargement.
 * - Les données déjà affichées sont conservées quand un rechargement échoue.
 */
@Injectable({ providedIn: 'root' })
export class NotificationCenterStore {
  private stream = inject(NotificationStream);
  private injector = inject(Injector);
  private destroyRef = inject(DestroyRef);

  private readonly list$ = new Subject<ListRequest>();
  private readonly summary$ = new Subject<void>();
  private listStarted = false;

  /** Filtres et page de la liste affichée (fixés par la page Notifications). */
  readonly request = signal<ListRequest>({ filters: NO_FILTERS, page: 0, size: 20 });

  /** Notifications de la page courante, dans l'ordre du service. */
  readonly items = signal<NotificationItem[]>([]);
  readonly totalElements = signal(0);
  /** Dernières notifications, plus récentes d'abord (aperçu de la cloche). */
  readonly recent = signal<NotificationItem[]>([]);
  readonly counts = signal<NotificationCounts>(EMPTY_COUNTS);
  readonly unreadCount = computed(() => this.counts().unread);

  readonly loaded = signal(false);
  readonly loading = signal(false);
  /** Erreur du dernier chargement de la liste (les notifications déjà affichées restent visibles). */
  readonly error = signal<HttpErrorInfo | null>(null);
  /** Erreur de la dernière action (lu / non lu, tout lire). */
  readonly actionError = signal<HttpErrorInfo | null>(null);
  readonly lastSync = signal<Date | null>(null);

  /** Notification ouverte qui n'est pas dans la page courante (lien depuis la cloche, notification liée). */
  readonly opened = signal<NotificationItem | null>(null);
  /** Autres notifications du même incident que la notification sélectionnée. */
  readonly related = signal<NotificationItem[]>([]);

  /** Flux temps réel : état de connexion et délai avant la prochaine reconnexion. */
  readonly connected = this.stream.connected;
  readonly retryInMs = this.stream.retryInMs;

  constructor() {
    this.stream.received$.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((n) => {
      if (n.dto) {
        this.onLive(toItem(n.dto));
      } else {
        // Message texte d'une ancienne version du service (pendant une mise à jour progressive) : il compte
        // sur la cloche ; la liste sera relue avec le résumé.
        this.counts.update((c) => ({ ...c, total: c.total + 1, unread: c.unread + 1, last24h: c.last24h + 1 }));
        this.summary$.next();
      }
    });
    this.summary$
      .pipe(
        debounceTime(300),
        switchMap(() => this.fetchSummaryAndRecent()),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe();
    // À chaque ouverture du flux (démarrage de l'application, reconnexion), la cloche relit le nombre de non lues
    // et les dernières notifications : rien n'est manqué pendant une coupure.
    this.stream.opened$.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.summary$.next());
  }

  /** Client de l'API (chargé à la première utilisation). */
  private api(): NotificationApi | null {
    return this.injector.get(NotificationApi);
  }

  /** Dernières notifications, de la plus récente à la plus ancienne (aperçu de la cloche). */
  latest(count: number): NotificationItem[] {
    return this.recent().slice(0, count);
  }

  /** Change les filtres ou la page et recharge la liste. */
  query(filters: NotificationFilters, page: number, size: number): void {
    this.request.set({ filters, page, size });
    this.load();
  }

  /** Recharge la liste et les compteurs. Annule tout chargement précédent encore en cours. */
  load(): void {
    this.ensureListStarted();
    this.loading.set(true);
    this.list$.next(this.request());
    this.summary$.next();
  }

  private ensureListStarted(): void {
    if (this.listStarted) {
      return;
    }
    this.listStarted = true;
    this.list$
      .pipe(
        // switchMap : une requête devenue inutile est annulée.
        switchMap((req) => this.fetchList(req)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe();
  }

  private fetchList(req: ListRequest): Observable<unknown> {
    const api = this.api();
    if (!api) {
      this.loading.set(false);
      return of(null);
    }
    return api.list(toQueryParams(req.filters, req.page, req.size, Date.now())).pipe(
      tap((page) => {
        this.items.set(page.content.map(toItem));
        this.totalElements.set(page.totalElements);
        this.loading.set(false);
        this.loaded.set(true);
        this.error.set(null);
        this.lastSync.set(new Date());
      }),
      catchError((err: unknown) => {
        this.loading.set(false);
        this.error.set(describeHttpError(err, 'les notifications'));
        return of(null);
      }),
    );
  }

  private fetchSummaryAndRecent(): Observable<unknown> {
    const api = this.api();
    if (!api) {
      return of(null);
    }
    return forkJoin({
      summary: api.summary().pipe(catchError(() => of(null))),
      recent: api.list({ page: '0', size: String(RECENT_SIZE), sort: 'occurredAt,desc' }).pipe(
        map((p) => p.content.map(toItem)),
        catchError(() => of(null)),
      ),
    }).pipe(
      tap(({ summary, recent }) => {
        if (summary) this.counts.set(summary);
        if (recent) this.recent.set(recent);
      }),
    );
  }

  /* ---- temps réel ---- */

  private onLive(item: NotificationItem): void {
    this.recent.update((list) => [item, ...list.filter((n) => n.id !== item.id)].slice(0, RECENT_SIZE));
    this.counts.update((c) => ({
      ...c,
      total: c.total + 1,
      unread: c.unread + 1,
      critical: c.critical + (item.severity === 'CRITICAL' ? 1 : 0),
      criticalUnread: c.criticalUnread + (item.severity === 'CRITICAL' ? 1 : 0),
      last24h: c.last24h + 1,
    }));
    const req = this.request();
    if (this.loaded() && req.page === 0 && req.filters.order === 'desc' && matchesFilters(item, req.filters, Date.now())) {
      if (!this.items().some((n) => n.id === item.id)) {
        this.items.update((list) => [item, ...list].slice(0, req.size));
        this.totalElements.update((t) => t + 1);
      }
    }
    // Les compteurs exacts sont relus peu après (une rafale de messages ne fait qu'une requête).
    this.summary$.next();
  }

  /* ---- sélection ---- */

  /** Charge une notification absente de la page courante, puis l'historique de son incident. */
  open(id: number): void {
    const api = this.api();
    const local = this.items().find((n) => n.id === id) ?? this.recent().find((n) => n.id === id) ?? null;
    this.opened.set(local);
    this.related.set([]);
    if (!api) {
      return;
    }
    api.detail(id)
      .pipe(catchError(() => of(null)))
      .subscribe((dto) => {
        if (!dto) return;
        const item = toItem(dto);
        this.opened.set(item);
        if (item.incidentId !== null) {
          api.list({ incidentId: String(item.incidentId), page: '0', size: '50', sort: 'occurredAt,asc' })
            .pipe(catchError(() => of(null)))
            .subscribe((page) => this.related.set(page ? page.content.map(toItem).filter((n) => n.id !== id) : []));
        }
      });
  }

  /* ---- état de lecture ---- */

  setRead(key: string, read: boolean): void {
    const api = this.api();
    const id = Number(key);
    const before = this.findItem(id);
    if (!api || !before || before.read === read) {
      return;
    }
    // Mise à jour immédiate, annulée si le service refuse.
    this.patchItem(id, { read });
    this.counts.update((c) => this.shiftCounts(c, before, read ? -1 : 1));
    (read ? api.markRead(id) : api.markUnread(id)).subscribe({
      next: () => {
        this.actionError.set(null);
        this.summary$.next();
      },
      error: (err: unknown) => {
        this.patchItem(id, { read: before.read });
        this.counts.update((c) => this.shiftCounts(c, before, read ? 1 : -1));
        this.actionError.set(describeHttpError(err, "l'état de lecture"));
      },
    });
  }

  markAllRead(): void {
    const api = this.api();
    if (!api) {
      return;
    }
    api.markAllRead().subscribe({
      next: () => {
        this.actionError.set(null);
        const allRead = (list: NotificationItem[]) => list.map((n) => (n.read ? n : { ...n, read: true }));
        this.items.update(allRead);
        this.recent.update(allRead);
        this.opened.update((n) => (n ? { ...n, read: true } : n));
        this.related.update(allRead);
        this.counts.update((c) => ({ ...c, unread: 0, criticalUnread: 0, read: c.total }));
        // Avec le filtre « non lues », la liste doit se vider : on la relit.
        if (this.request().filters.tab !== 'all') {
          this.load();
        } else {
          this.summary$.next();
        }
      },
      error: (err: unknown) => this.actionError.set(describeHttpError(err, "l'état de lecture")),
    });
  }

  private findItem(id: number): NotificationItem | null {
    return (
      this.items().find((n) => n.id === id) ??
      this.recent().find((n) => n.id === id) ??
      (this.opened()?.id === id ? this.opened() : null) ??
      this.related().find((n) => n.id === id) ??
      null
    );
  }

  private patchItem(id: number, patch: Partial<NotificationItem>): void {
    const apply = (list: NotificationItem[]) => list.map((n) => (n.id === id ? { ...n, ...patch } : n));
    this.items.update(apply);
    this.recent.update(apply);
    this.related.update(apply);
    this.opened.update((n) => (n && n.id === id ? { ...n, ...patch } : n));
  }

  private shiftCounts(c: NotificationCounts, item: NotificationItem, unreadDelta: number): NotificationCounts {
    const critical = item.severity === 'CRITICAL' ? unreadDelta : 0;
    return {
      ...c,
      unread: Math.max(0, c.unread + unreadDelta),
      read: Math.max(0, c.read - unreadDelta),
      criticalUnread: Math.max(0, c.criticalUnread + critical),
    };
  }
}
