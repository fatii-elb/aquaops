import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { AppShell } from '../../core/layout/app-shell';
import { AuthService } from '../../core/auth.service';
import { NotificationStream } from '../../core/notification-stream';
import { Pagination } from '../../shared/pagination/pagination';
import { StateBlock } from '../../shared/state-block/state-block';
import { describeHttpError } from '../../shared/http-errors';
import { formatDateTime, priorityLabel, typeLabel } from '../incidents/incident-rules';
import { IncidentApi } from '../incidents/incident-api';
import { Incident } from '../incidents/incident.model';
import { InterventionApi } from './intervention-api';
import {
  INTERVENTION_STATUS_LABELS,
  Intervention,
  InterventionQuery,
  InterventionStatus,
  nextStatus,
} from './intervention.model';

/**
 * Page Interventions (menu latéral) : liste paginée de toutes les interventions, avec recherche et filtres.
 * Technicien : ses interventions seulement (le serveur l'impose). Superviseur et administrateur : toutes.
 * Les actions (affecter, changer le statut) réutilisent l'API existante ; le serveur reste seul juge des droits.
 */
@Component({
  selector: 'app-interventions-page',
  imports: [FormsModule, RouterLink, AppShell, Pagination, StateBlock],
  templateUrl: './interventions-page.html',
  host: { class: 'block' },
})
export class InterventionsPage implements OnInit {
  private api = inject(InterventionApi);
  private incidentApi = inject(IncidentApi);
  private destroyRef = inject(DestroyRef);
  protected readonly context = signal<{ missionId: number; data: Incident | null; error: boolean } | null>(null);
  protected readonly typeLabel = typeLabel;
  protected readonly priorityLabel = priorityLabel;
  private contextRequestId = 0;
  private auth = inject(AuthService);
  private route = inject(ActivatedRoute);
  private stream = inject(NotificationStream);

  // Champs du formulaire de filtres.
  q = '';
  status: InterventionStatus | '' = '';
  team = '';
  assignedTo = '';
  incidentId = '';
  from = '';
  to = '';
  mineOnly = false;
  /** Filtre précis sur un numéro d'intervention (lien depuis le journal d'audit : ?intervention=ID). */
  interventionId = '';

  protected readonly items = signal<Intervention[]>([]);
  protected readonly page = signal(0);
  protected readonly size = signal(20);
  protected readonly total = signal(0);
  protected readonly loading = signal(false);
  protected readonly loaded = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly busy = signal(false);

  protected readonly labels = INTERVENTION_STATUS_LABELS;
  protected readonly statuses = Object.keys(INTERVENTION_STATUS_LABELS) as InterventionStatus[];
  protected readonly formatDateTime = formatDateTime;

  /** Seule la réponse à la dernière requête compte. */
  private requestId = 0;

  /** Affecter une équipe : superviseur et administrateur (le serveur vérifie aussi). */
  protected canManage(): boolean {
    return this.auth.hasAnyRole(['superviseur', 'administrateur']);
  }

  /** Technicien : le serveur ne renvoie que ses interventions, le filtre « technicien » est donc inutile. */
  protected isTechnicianOnly(): boolean {
    return !this.canManage();
  }

  protected canAdvance(item: Intervention): boolean {
    if (!item.assignedTo || nextStatus(item.status) === null) return false;
    return this.canManage() || (!!item.assignedTo && item.assignedTo === this.auth.username);
  }

  protected next(item: Intervention): InterventionStatus | null {
    return nextStatus(item.status);
  }

  ngOnInit(): void {
    const applyRoute = (params: import('@angular/router').ParamMap) => {
      const linked = params.get('intervention');
      const linkedIncident = params.get('incident');
      this.interventionId = linked && /^\d+$/.test(linked) ? linked : '';
      this.incidentId = linkedIncident && /^\d+$/.test(linkedIncident) ? linkedIncident : '';
      this.load(0);
    };
    if (this.route.queryParamMap) this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(applyRoute);
    else applyRoute(this.route.snapshot.queryParamMap);
    this.stream.received$.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(n => {
      if (this.isTechnicianOnly() && n.dto?.type === 'INTERVENTION_ASSIGNED') this.load(this.page());
    });
  }

  protected openContext(item: Intervention): void {
    const request = ++this.contextRequestId;
    if (this.context()?.missionId === item.id) {
      this.context.set(null);
      return;
    }
    if (!this.items().some(i => i.id === item.id && i.assignedTo === this.auth.username)) return;
    this.context.set({ missionId: item.id, data: null, error: false });
    this.incidentApi.get(item.incidentId).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: data => { if (request === this.contextRequestId) this.context.set({ missionId: item.id, data, error: false }); },
      error: () => { if (request === this.contextRequestId) this.context.set({ missionId: item.id, data: null, error: true }); },
    });
  }

  protected quickStatus(status: InterventionStatus | ''): void {
    this.status = status;
    this.load(0);
  }

  protected apply(): void {
    if (this.from && this.to && this.from > this.to) {
      this.error.set('La date de début doit précéder la date de fin.');
      return;
    }
    if (this.incidentId.trim() !== '' && !/^\d+$/.test(this.incidentId.trim())) {
      this.error.set("L'identifiant d'incident doit être un nombre.");
      return;
    }
    this.load(0);
  }

  protected reset(): void {
    this.q = '';
    this.status = '';
    this.team = '';
    this.assignedTo = '';
    this.incidentId = '';
    this.from = '';
    this.to = '';
    this.mineOnly = false;
    this.interventionId = '';
    this.load(0);
  }

  protected changePage(page: number): void {
    this.load(page);
  }

  protected changeSize(size: number): void {
    this.size.set(size);
    this.load(0);
  }

  protected emptyMessage(): string {
    if (this.q || this.status || this.team || this.assignedTo || this.incidentId || this.interventionId || this.from || this.to || this.mineOnly) {
      return 'Aucune intervention ne correspond à ces filtres. Réinitialisez les filtres pour élargir la recherche.';
    }
    return this.isTechnicianOnly()
      ? 'Aucune mission ne vous est affectée. Le superviseur doit vous affecter une intervention avec votre identifiant de connexion.'
      : 'Aucune intervention créée. Ouvrez un incident pour créer puis affecter une intervention.';
  }

  protected retry(): void {
    this.load(this.page());
  }


  /** Le serveur reste juge : un autre utilisateur reçoit 403, affiché ici. */
  protected advance(item: Intervention): void {
    const status = nextStatus(item.status);
    if (status && this.canAdvance(item)) {
      this.run(this.api.changeStatus(item.id, status), 'Changement de statut impossible.');
    }
  }

  protected statusClass(status: InterventionStatus): string {
    return status === 'DONE'
      ? 'bg-tertiary text-on-tertiary'
      : status === 'IN_PROGRESS'
        ? 'bg-primary text-on-primary'
        : 'bg-surface-container-high text-on-surface';
  }

  private query(page: number): InterventionQuery {
    const query: InterventionQuery = { page, size: this.size() };
    if (this.q.trim()) query.q = this.q.trim();
    if (this.status) query.status = this.status;
    if (this.team.trim()) query.team = this.team.trim();
    if (this.mineOnly && this.auth.username) query.assignedTo = this.auth.username;
    else if (this.assignedTo.trim()) query.assignedTo = this.assignedTo.trim();
    if (this.incidentId.trim()) query.incidentId = Number(this.incidentId.trim());
    if (this.interventionId) query.id = Number(this.interventionId);
    if (this.from) query.from = `${this.from}T00:00:00Z`;
    if (this.to) query.to = `${this.to}T23:59:59Z`;
    return query;
  }

  private load(page: number): void {
    const id = ++this.requestId;
    ++this.contextRequestId;
    this.context.set(null);
    this.loading.set(true);
    this.error.set(null);
    this.api.search(this.query(page)).subscribe({
      next: (result) => {
        if (id !== this.requestId) return;
        this.items.set(this.isTechnicianOnly() && this.auth.hasAnyRole(['technicien'])
          ? result.content.filter(item => !!this.auth.username && item.assignedTo === this.auth.username)
          : result.content);
        this.page.set(result.page);
        this.total.set(result.totalElements);
        this.loading.set(false);
        this.loaded.set(true);
      },
      error: (err: unknown) => {
        if (id !== this.requestId) return;
        this.items.set([]);
        this.total.set(0);
        this.error.set(describeHttpError(err, 'les interventions').message);
        this.loading.set(false);
        this.loaded.set(true);
      },
    });
  }

  private run(call: ReturnType<InterventionApi['create']>, fallback: string): void {
    if (this.busy()) return;
    this.actionError.set(null);
    this.busy.set(true);
    call.subscribe({
      next: () => {
        this.busy.set(false);
        this.load(this.page());
      },
      error: (err) => {
        this.busy.set(false);
        this.actionError.set(
          err?.status === 403
            ? 'Action refusée : seul le technicien assigné ou un superviseur peut le faire.'
            : err?.status === 409
              ? (err?.error?.message ?? 'Action impossible dans l’état actuel de l’intervention.')
              : fallback,
        );
      },
    });
  }
}
