import { Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { AuthService } from '../../../core/auth.service';
import { CanAccessDirective } from '../../../core/can-access.directive';
import { NotificationStream } from '../../../core/notification-stream';
import { RouterLink } from '@angular/router';
import { InterventionApi } from '../../interventions/intervention-api';
import { Intervention } from '../../interventions/intervention.model';
import { InterventionList } from '../../interventions/intervention-list';
import { IncidentApi, errorMessage } from '../incident-api';
import {
  actionLabel,
  buttonLabel,
  delaySeconds,
  formatDateTime,
  formatTime,
  incidentCode,
  isClosed,
  nextStatuses,
  priorityClass,
  priorityLabel,
  statusClass,
  statusLabel,
  typeLabel,
} from '../incident-rules';
import { HistoryEntry, Incident, IncidentStatus } from '../incident.model';
import { ZoneNames } from '../zone-names';

/** Panneau de droite : l'incident choisi, ses actions, sa chronologie et son journal de bord. */
@Component({
  selector: 'app-incident-panel',
  imports: [InterventionList, RouterLink, CanAccessDirective],
  templateUrl: './incident-panel.html',
  host: { class: 'flex flex-col gap-space-lg' },
})
export class IncidentPanel {
  private api = inject(IncidentApi);
  private missions = inject(InterventionApi);
  private auth = inject(AuthService);
  private stream = inject(NotificationStream);
  protected zones = inject(ZoneNames);

  readonly incidentId = input.required<number>();
  /** Émis après une action réussie, pour que la liste se mette à jour. */
  readonly changed = output<void>();

  protected readonly incident = signal<Incident | null>(null);
  protected readonly history = signal<HistoryEntry[]>([]);
  protected readonly notFound = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly assignee = signal('');
  protected readonly technicians = signal<{ username: string; firstName: string; lastName: string }[]>([]);
  protected readonly directoryLoading = signal(false);
  protected readonly directoryError = signal(false);
  protected readonly missionRevision = signal(0);
  protected readonly missionError = signal<string | null>(null);
  protected readonly currentMissions = signal<Intervention[] | null>(null);
  protected readonly canRepairMission = computed(() => {
    const inc = this.incident(), items = this.currentMissions();
    return inc?.status === 'ASSIGNED' && !!inc.assignee && this.auth.hasAnyRole(['administrateur', 'superviseur']) &&
      (!!this.missionError() || (items !== null && !items.some(item => item.status !== 'DONE' && item.assignedTo === inc.assignee)));
  });
  protected missionsLoaded(items: Intervention[]): void { this.currentMissions.set(items); }
  protected readonly commentText = signal('');

  private readonly next = computed(() => {
    const current = this.incident();
    if (!current) return [];
    const allowed = nextStatuses(current.status);
    if (this.auth.hasAnyRole(['administrateur', 'superviseur'])) return allowed;
    if (this.auth.hasAnyRole(['operateur'])) return allowed.filter(status => status === 'CONFIRMED');
    return [];
  });
  /** Étapes suivantes (confirmer, démarrer, résoudre) : boutons principaux. */
  protected readonly forward = computed(() => this.next().filter((s) => s !== 'ASSIGNED' && s !== 'CLOSED'));
  protected readonly canAssign = computed(() => this.next().includes('ASSIGNED'));
  protected readonly canClose = computed(() => this.next().includes('CLOSED'));
  protected readonly finished = computed(() => this.incident()?.status === 'CLOSED');
  protected readonly canComment = computed(() => {
    const current = this.incident();
    return current !== null && !isClosed(current.status);
  });
  /** Chronologie : tout sauf les commentaires. */
  protected readonly events = computed(() => this.history().filter((e) => e.action !== 'COMMENTED'));
  /** Journal de bord : les commentaires. */
  protected readonly notes = computed(() => this.history().filter((e) => e.action === 'COMMENTED'));
  protected readonly delay = computed(() => {
    const current = this.incident();
    return current ? delaySeconds(current.measuredAt, current.createdAt) : null;
  });

  constructor() {
    this.zones.load();
    // On (re)charge quand on change d'incident et à chaque notification reçue.
    effect(() => {
      const id = this.incidentId();
      this.stream.tick();
      untracked(() => this.load(id));
    });
  }

  protected loadTechnicians(): void {
    this.directoryLoading.set(true);
    this.directoryError.set(false);
    this.technicians.set([]);
    this.missions.technicians().subscribe({
      next: users => { this.technicians.set(users); this.directoryLoading.set(false); },
      error: () => { this.directoryError.set(true); this.directoryLoading.set(false); },
    });
  }

  protected repairMission(): void {
    const current = this.incident();
    if (!current?.assignee || !this.canRepairMission() || this.busy()) return;
    this.busy.set(true);
    this.missionError.set(null);
    this.missions.ensureMission(current.id, current.assignee).subscribe({
      next: result => {
        this.busy.set(false);
        if (current.id === this.incidentId()) { this.incident.set(result.incident); this.missionRevision.update(n => n + 1); this.loadHistory(current.id); this.changed.emit(); }
      },
      error: err => { this.busy.set(false); this.missionError.set(errorMessage(err, 'Mission non synchronisée. Vérifiez le technicien et réessayez.')); },
    });
  }

  private load(id: number): void {
    if (this.incident()?.id !== id) {
      this.incident.set(null);
      this.history.set([]);
      this.notFound.set(false);
      this.error.set(null);
      this.assignee.set('');
      this.commentText.set('');
      this.missionError.set(null);
      this.currentMissions.set(null);
    }
    this.api.get(id).subscribe({
      next: (incident) => {
        if (id !== this.incidentId()) {
          return;
        }
        this.incident.set(incident);
        if (incident.status === 'CONFIRMED' && this.auth.hasAnyRole(['administrateur', 'superviseur']) && !this.directoryLoading() && !this.technicians().length && !this.directoryError()) this.loadTechnicians();
        this.notFound.set(false);
        if (incident.assignee && !this.assignee()) {
          this.assignee.set(incident.assignee);
        }
      },
      error: (err) => {
        if (id !== this.incidentId()) {
          return;
        }
        this.notFound.set(err?.status === 404);
        this.error.set(errorMessage(err, "Impossible de charger l'incident."));
      },
    });
    this.loadHistory(id);
  }

  private loadHistory(id: number): void {
    this.api.history(id).subscribe({
      next: (entries) => id === this.incidentId() && this.history.set(entries),
      error: () => id === this.incidentId() && this.history.set([]),
    });
  }

  /** Confirmer, affecter, démarrer, résoudre ou clore. Le serveur refuse une transition interdite (message affiché). */
  protected change(status: IncidentStatus): void {
    const current = this.incident();
    if (!current || this.busy() || !this.next().includes(status)) {
      return;
    }
    let assignee = current.assignee;
    if (status === 'ASSIGNED') {
      assignee = this.assignee().trim();
      if (!assignee || !this.technicians().some(t => t.username === assignee)) {
        this.error.set('Indique le technicien à affecter.');
        return;
      }
    }
    this.error.set(null);
    this.busy.set(true);
    if (status === 'ASSIGNED' && assignee) {
      this.missionError.set(null);
      this.missions.ensureMission(current.id, assignee).subscribe({
        next: result => {
          this.busy.set(false);
          if (current.id !== this.incidentId()) return;
          this.incident.set(result.incident);
          this.loadHistory(current.id);
          this.missionRevision.update(n => n + 1);
          this.changed.emit();
        },
        error: err => {
          this.busy.set(false);
          if (current.id !== this.incidentId()) return;
          this.missionError.set(errorMessage(err, 'Affectation non confirmée. Vérifiez l’état de l’incident et réessayez.'));
          this.load(current.id); // Une réponse perdue peut cacher un commit distant.
          this.missionRevision.update(n => n + 1);
          this.changed.emit();
        },
      });
      return;
    }
    this.api.update(current.id, { status, assignee, actor: this.auth.username || 'anonyme' }).subscribe({
      next: (updated) => {
        this.incident.set(updated);
        if (updated.status === 'CONFIRMED' && this.auth.hasAnyRole(['administrateur', 'superviseur']) && !this.directoryLoading() && !this.technicians().length) this.loadTechnicians();
        this.busy.set(false);
        this.loadHistory(updated.id);
        this.changed.emit();
      },
      error: (err) => {
        this.busy.set(false);
        this.error.set(errorMessage(err, 'Action impossible.'));
      },
    });
  }

  protected sendComment(): void {
    const current = this.incident();
    const text = this.commentText().trim();
    if (!current || !text || this.busy()) {
      return;
    }
    this.error.set(null);
    this.busy.set(true);
    this.api.addComment(current.id, text, this.auth.username || 'anonyme').subscribe({
      next: () => {
        this.commentText.set('');
        this.busy.set(false);
        this.loadHistory(current.id);
      },
      error: (err) => {
        this.busy.set(false);
        this.error.set(errorMessage(err, 'Commentaire refusé.'));
      },
    });
  }

  protected buttonClass(status: IncidentStatus): string {
    return status === 'RESOLVED' ? 'bg-tertiary text-on-tertiary hover:bg-tertiary-container' : 'bg-primary text-on-primary hover:brightness-110';
  }

  protected readonly code = incidentCode;
  protected readonly statusLabel = statusLabel;
  protected readonly statusClass = statusClass;
  protected readonly priorityLabel = priorityLabel;
  protected readonly priorityClass = priorityClass;
  protected readonly typeLabel = typeLabel;
  protected readonly actionLabel = actionLabel;
  protected readonly buttonLabel = buttonLabel;
  protected readonly formatDateTime = formatDateTime;
  protected readonly formatTime = formatTime;
}
