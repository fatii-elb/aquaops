import { Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { SeverityBadge } from '../../../shared/badges/severity-badge';
import { StatusBadge } from '../../../shared/badges/status-badge';
import { Incident } from '../../incidents/incident.model';
import { AnomalyContext } from '../anomaly-context';
import { Anomaly, AnomalyDetails, typeLabel } from '../anomaly.model';
import { formatDuration, secondsBetween } from '../anomaly-rules';

/** Fiche d'une anomalie : identité, horodatages, délais et incident associé. */
@Component({
  selector: 'app-anomaly-detail',
  imports: [RouterLink, SeverityBadge, StatusBadge],
  templateUrl: './anomaly-detail.html',
  host: { '(document:keydown.escape)': 'closed.emit()' },
})
export class AnomalyDetail {
  readonly anomaly = input.required<Anomaly>();
  readonly zoneName = input.required<string>();
  readonly sensorName = input.required<string>();
  readonly incident = input<Incident | null>(null);

  readonly closed = output<void>();

  private ctx = inject(AnomalyContext);
  private destroyRef = inject(DestroyRef);
  /** Règle, version et preuves ; nulles tant que le service n'a pas répondu. */
  protected readonly details = signal<AnomalyDetails | null>(null);
  private readonly anomalyId = computed(() => this.anomaly().id);
  protected readonly evidence = computed(() =>
    Object.entries(this.details()?.evidence ?? {}).map(([key, value]) => ({
      key,
      value: typeof value === 'object' && value !== null ? JSON.stringify(value) : String(value),
    })),
  );

  constructor() {
    // On recharge la fiche seulement quand on change d'anomalie, pas à chaque rafraîchissement de la liste.
    effect(() => {
      const id = this.anomalyId();
      untracked(() => {
        this.details.set(null);
        this.ctx
          .details$(id)
          .pipe(takeUntilDestroyed(this.destroyRef))
          .subscribe((d) => {
            if (id === this.anomalyId()) {
              this.details.set(d);
            }
          });
      });
    });
  }

  protected readonly label = computed(() => typeLabel(this.anomaly().type));
  /** Délai entre la mesure et la détection (NFR-02 : 10 s au plus pour 95 % des cas). */
  protected readonly detectionDelay = computed(() =>
    formatDuration(secondsBetween(this.anomaly().measuredAt, this.anomaly().detectedAt)),
  );
  protected readonly duration = computed(() =>
    formatDuration(secondsBetween(this.anomaly().detectedAt, this.anomaly().resolvedAt)),
  );

  protected date(iso: string | null): string {
    return iso ? new Date(iso).toLocaleString('fr-FR') : '—';
  }
}
