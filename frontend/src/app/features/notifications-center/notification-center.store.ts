import { DestroyRef, Injectable, Injector, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, debounceTime, forkJoin, map, merge, of, switchMap, tap } from 'rxjs';
import { AuthService } from '../../core/auth.service';
import { NotificationStream } from '../../core/notification-stream';
import { HttpErrorInfo, describeHttpError } from '../../shared/http-errors';
import { Incident } from '../incidents/incident.model';
import { IncidentApi } from '../incidents/incident-api';
import { NotificationApi } from './notification-api';
import { loadReadKeys, saveReadKeys } from './notification-read-state';
import { LiveMessage, countItems, mergeMessages, toItem } from './notification.rules';

/**
 * État partagé des notifications : la page, la cloche de l'en-tête et les compteurs lisent le même store.
 * - Les messages reçus en direct s'accumulent dès la création du store (flux existant, aucune seconde connexion).
 * - L'historique du service et les incidents ne sont chargés qu'à l'ouverture de la page (aucune requête ailleurs).
 * - Les données déjà affichées sont conservées quand un rechargement échoue.
 */
@Injectable({ providedIn: 'root' })
export class NotificationCenterStore {
  private stream = inject(NotificationStream);
  private auth = inject(AuthService);
  private injector = inject(Injector);
  private destroyRef = inject(DestroyRef);

  private readonly user = this.auth.username || 'anonyme';
  private readonly full$ = new Subject<void>();
  private readonly incidentsOnly$ = new Subject<void>();
  private started = false;

  readonly history = signal<string[]>([]);
  readonly live = signal<LiveMessage[]>([]);
  readonly incidents = signal<ReadonlyMap<number, Incident>>(new Map());
  readonly readKeys = signal<ReadonlySet<string>>(loadReadKeys(this.user));

  readonly loaded = signal(false);
  readonly loading = signal(false);
  /** Erreur du dernier chargement de l'historique (les messages déjà reçus restent affichés). */
  readonly error = signal<HttpErrorInfo | null>(null);
  readonly lastSync = signal<Date | null>(null);

  /** Flux temps réel : état de connexion et délai avant la prochaine reconnexion. */
  readonly connected = this.stream.connected;
  readonly retryInMs = this.stream.retryInMs;

  readonly items = computed(() =>
    mergeMessages(this.history(), this.live()).map((m) => toItem(m, this.incidents(), this.readKeys())),
  );
  readonly counts = computed(() => countItems(this.items()));
  readonly unreadCount = computed(() => this.counts().unread);

  constructor() {
    this.stream.received$.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((n) => {
      this.live.update((list) => [...list.slice(-499), { raw: n.raw ?? n.text, receivedAt: n.receivedAt }]);
      // Une nouvelle notification peut concerner un incident récent : on met à jour ses informations (sans les rafraîchir à chaque message).
      if (this.started) {
        this.incidentsOnly$.next();
      }
    });
  }

  /** Dernières notifications, de la plus récente à la plus ancienne (aperçu de la cloche). */
  latest(count: number) {
    const all = this.items();
    return all.slice(-count).reverse();
  }

  /** Charge (ou recharge) l'historique et les incidents. Annule tout chargement précédent encore en cours. */
  load(): void {
    this.ensureStarted();
    this.loading.set(true);
    this.full$.next();
  }

  private ensureStarted(): void {
    if (this.started) {
      return;
    }
    this.started = true;
    merge(
      this.full$.pipe(map(() => 'full' as const)),
      this.incidentsOnly$.pipe(debounceTime(800), map(() => 'incidents' as const)),
    )
      .pipe(
        // switchMap : une requête devenue inutile est annulée.
        switchMap((kind) => (kind === 'full' ? this.fetchAll() : this.fetchIncidents())),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe();
  }

  private incidentList$() {
    return this.injector.get(IncidentApi).list().pipe(catchError(() => of([] as Incident[])));
  }

  private fetchAll() {
    return forkJoin({
      history: this.injector.get(NotificationApi).list().pipe(
        map((list) => ({ list, error: null as HttpErrorInfo | null })),
        catchError((err: unknown) => of({ list: null as string[] | null, error: describeHttpError(err, 'les notifications') })),
      ),
      incidents: this.incidentList$(),
    }).pipe(
      tap(({ history, incidents }) => {
        this.loading.set(false);
        this.error.set(history.error);
        if (history.list) {
          this.history.set(history.list);
          this.loaded.set(true);
          this.lastSync.set(new Date());
        }
        this.setIncidents(incidents);
      }),
    );
  }

  private fetchIncidents() {
    return this.incidentList$().pipe(tap((incidents) => this.setIncidents(incidents)));
  }

  private setIncidents(list: Incident[]): void {
    if (list.length > 0 || this.incidents().size === 0) {
      this.incidents.set(new Map(list.map((i) => [i.id, i])));
    }
  }

  /* ---- état de lecture ---- */

  setRead(key: string, read: boolean): void {
    this.readKeys.update((keys) => {
      const next = new Set(keys);
      if (read) {
        next.delete(key); // réinsertion : la clé devient la plus récente
        next.add(key);
      } else {
        next.delete(key);
      }
      saveReadKeys(this.user, next);
      return next;
    });
  }

  markAllRead(): void {
    this.readKeys.update((keys) => {
      const next = new Set(keys);
      for (const item of this.items()) {
        next.add(item.key);
      }
      saveReadKeys(this.user, next);
      return next;
    });
  }
}
