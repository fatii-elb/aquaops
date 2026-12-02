import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { SeverityBadge } from '../../../shared/badges/severity-badge';
import { Severity } from '../../../shared/badges/badge-labels';
import { CATEGORY_ICONS, CATEGORY_LABELS, NotificationGroup, NotificationItem } from '../notification.model';
import { relativeTime } from '../notification.rules';

const TINT: Record<Severity, string> = {
  CRITICAL: 'bg-error-container text-on-error-container',
  HIGH: 'bg-amber-100 text-amber-900',
  MEDIUM: 'bg-secondary-container text-on-secondary-container',
  LOW: 'bg-primary-fixed text-on-primary-fixed-variant',
};

/** Liste des notifications regroupées par période : sélection, état lu / non lu, navigation au clavier. */
@Component({
  selector: 'app-notification-list',
  imports: [SeverityBadge],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './notification-list.html',
})
export class NotificationList {
  readonly groups = input.required<NotificationGroup[]>();
  readonly selectedKey = input<string | null>(null);
  /** Instant de référence des horodatages relatifs. */
  readonly now = input.required<number>();
  /** Nom de zone à afficher pour un identifiant. */
  readonly zoneName = input<(id: number) => string>((id) => `Zone ${id}`);

  readonly selected = output<string>();
  readonly toggleRead = output<string>();
  /** Déplacement demandé au clavier : -1, +1, ou « first » / « last ». */
  readonly move = output<number | 'first' | 'last'>();

  protected readonly icons = CATEGORY_ICONS;
  protected readonly labels = CATEGORY_LABELS;

  protected tint(item: NotificationItem): string {
    return item.severity ? TINT[item.severity] : 'bg-surface-container-high text-on-surface-variant';
  }

  protected when(item: NotificationItem): string {
    return relativeTime(item.at, this.now());
  }

  protected exact(item: NotificationItem): string {
    return item.at ? new Date(item.at).toLocaleString('fr-FR') : 'Date non fournie par le service';
  }

  protected label(item: NotificationItem): string {
    return `${item.read ? 'Lue' : 'Non lue'} : ${item.title}`;
  }

  protected onKey(event: KeyboardEvent): void {
    const target = { ArrowDown: 1, ArrowUp: -1, Home: 'first', End: 'last' } as const;
    const move = target[event.key as keyof typeof target];
    if (move !== undefined) {
      event.preventDefault();
      this.move.emit(move);
    }
  }
}
