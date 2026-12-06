import { Component, input, output } from '@angular/core';
import { ZoneState, ZoneStatus } from '../data/dashboard.model';
import { ZONE_STATE_LABELS } from '../data/dashboard-format';

/**
 * Une carte par zone (T-10). Les données viennent du Dashboard (GET /api/dashboard/overview) : l'état est calculé
 * par dashboard-service à partir des incidents, des anomalies et des capteurs silencieux. Un clic ouvre les incidents
 * de la zone.
 */
@Component({
  selector: 'app-zone-cards',
  templateUrl: './zone-cards.html',
})
export class ZoneCards {
  readonly zones = input<ZoneStatus[]>([]);
  readonly select = output<number>();

  label(state: ZoneState): string {
    return ZONE_STATE_LABELS[state] ?? state;
  }

  icon(state: ZoneState): string {
    return (
      { NORMAL: 'check_circle', ALERTE: 'warning', CRITIQUE: 'error', INCONNU: 'help' }[state] ??
      'help'
    );
  }

  // Classes de la charte « Hydro Precision » (styles.css) : une bordure gauche colorée par état.
  cardClass(state: ZoneState): string {
    return (
      {
        NORMAL: 'border-tertiary',
        ALERTE: 'border-amber-500',
        CRITIQUE: 'border-error',
        INCONNU: 'border-outline-variant',
      }[state] ?? 'border-outline-variant'
    );
  }

  badgeClass(state: ZoneState): string {
    return (
      {
        NORMAL: 'bg-tertiary-fixed/30 text-tertiary',
        ALERTE: 'bg-amber-100 text-amber-800',
        CRITIQUE: 'bg-error-container text-on-error-container',
        INCONNU: 'bg-surface-container-high text-on-surface',
      }[state] ?? 'bg-surface-container-high text-on-surface'
    );
  }

  value(v: number | null, unit: string): string {
    return v === null ? '—' : `${v.toFixed(1)} ${unit}`;
  }

  time(iso: string | null): string {
    return iso ? new Date(iso).toLocaleTimeString('fr-FR') : '—';
  }
}
