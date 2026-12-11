import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { SeverityBadge } from '../../../shared/badges/severity-badge';
import { CATEGORY_ICONS, CATEGORY_LABELS, NotificationItem } from '../notification.model';
import { incidentStatusLabel, relativeTime } from '../notification.rules';

/** Détail de la notification sélectionnée : contexte, incident et anomalie liés, historique de l'incident, actions. */
@Component({
  selector: 'app-notification-detail',
  imports: [RouterLink, SeverityBadge],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './notification-detail.html',
})
export class NotificationDetail {
  readonly item = input.required<NotificationItem>();
  /** Autres notifications du même incident (historique associé). */
  readonly related = input<NotificationItem[]>([]);
  readonly zoneName = input<string | null>(null);
  readonly now = input.required<number>();

  readonly closed = output<void>();
  readonly toggleRead = output<string>();
  readonly selectRelated = output<string>();

  protected readonly categoryLabel = computed(() => CATEGORY_LABELS[this.item().category]);
  protected readonly icon = computed(() => CATEGORY_ICONS[this.item().category]);
  protected readonly status = computed(() => incidentStatusLabel(this.item().incidentStatus));
  protected readonly exactDate = computed(() => {
    const at = this.item().at;
    return at ? new Date(at).toLocaleString('fr-FR') : 'Inconnue';
  });
  protected readonly sourceLabel = computed(() =>
    this.item().category === 'INTERVENTION_ASSIGNED' ? 'Service des interventions' : this.item().category === 'MANUAL_MESSAGE' ? 'Message d’un collaborateur' : this.item().category === 'ANOMALY_DETECTED' ? 'Service de détection' : 'Service des incidents',
  );

  protected when(item: NotificationItem): string {
    return relativeTime(item.at, this.now());
  }
}
