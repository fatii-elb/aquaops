import { Component, effect, inject, input, output, signal, untracked } from '@angular/core';
import { AuthService } from '../../core/auth.service';
import { INTERVENTION_STATUS_ROLES } from '../../core/permissions';
import { errorMessage } from '../incidents/incident-api';
import { formatDateTime } from '../incidents/incident-rules';
import { InterventionApi } from './intervention-api';
import { INTERVENTION_STATUS_LABELS, Intervention, InterventionStatus, nextStatus } from './intervention.model';

/** Interventions d'un incident : créer, affecter, faire avancer le statut (FR-19, FR-20). */
@Component({
  selector: 'app-intervention-list',
  templateUrl: './intervention-list.html',
  host: { class: 'block' },
})
export class InterventionList {
  private api = inject(InterventionApi);
  private auth = inject(AuthService);

  readonly incidentId = input.required<number>();
  readonly incidentClosed = input(false);
  readonly revision = input(0);
  readonly missionsLoaded = output<Intervention[]>();

  protected readonly items = signal<Intervention[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);

  constructor() {
    effect(() => {
      const id = this.incidentId();
      this.revision();
      untracked(() => this.load(id));
    });
  }

  /** Créer et affecter : réservé au superviseur et à l'administrateur (le serveur vérifie aussi). */
  protected canManage(): boolean {
    return this.auth.hasAnyRole(['superviseur', 'administrateur']);
  }

  /** Démarrer / Terminer : technicien, superviseur, administrateur (même règle que le serveur). Masqué sinon. */
  protected next(item: Intervention): InterventionStatus | null {
    return !this.incidentClosed() && !!item.assignedTo && this.auth.hasAnyRole([...INTERVENTION_STATUS_ROLES]) &&
      (this.canManage() || (!!item.assignedTo && item.assignedTo === this.auth.username))
      ? nextStatus(item.status) : null;
  }

  protected load(id: number): void {
    this.api.list(id).subscribe({
      next: (list) => {
        if (id !== this.incidentId()) return;
        const visible = this.canManage() ? list : list.filter(item => !!item.assignedTo && item.assignedTo === this.auth.username);
        this.items.set(visible);
        this.missionsLoaded.emit(visible);
      },
      error: (err) => this.error.set(errorMessage(err, 'Impossible de charger les interventions.')),
    });
  }

  /** Le serveur reste juge : un 403 éventuel est affiché ici. */
  protected advance(item: Intervention): void {
    const status = nextStatus(item.status);
    if (status) {
      this.run(this.api.changeStatus(item.id, status), 'Changement de statut impossible.');
    }
  }

  private run(call: ReturnType<InterventionApi['create']>, fallback: string): void {
    if (this.busy()) {
      return;
    }
    this.error.set(null);
    this.busy.set(true);
    call.subscribe({
      next: () => {
        this.busy.set(false);
        this.load(this.incidentId());
      },
      error: (err) => {
        this.busy.set(false);
        this.error.set(
          err?.status === 403
            ? 'Action refusée : seul le technicien assigné ou un superviseur peut le faire.'
            : errorMessage(err, fallback),
        );
      },
    });
  }

  protected statusClass(status: InterventionStatus): string {
    return status === 'DONE'
      ? 'bg-tertiary text-on-tertiary'
      : status === 'IN_PROGRESS'
        ? 'bg-primary text-on-primary'
        : 'bg-surface-container-high text-on-surface';
  }

  protected readonly labels = INTERVENTION_STATUS_LABELS;
  protected readonly formatDateTime = formatDateTime;
}