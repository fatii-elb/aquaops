import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { UserManagement } from './user-management';
import { AppShell } from '../../core/layout/app-shell';
import { describeHttpError } from '../../shared/http-errors';
import { StateBlock } from '../../shared/state-block/state-block';
import { InterventionApi } from '../interventions/intervention-api';
import { ADMIN_TOOLS, TeamSummary, summarizeTeams } from './administration-rules';

/**
 * Page Administration (FE-12). Réservée à l'administrateur (voir app.routes.ts).
 * Gestion des utilisateurs via le backend, sans console Keycloak pour les comptes métier.
 * Les équipes sont en lecture seule : aucune API d'équipes n'existe, l'équipe est saisie à l'affectation.
 */
@Component({
  selector: 'app-administration',
  imports: [AppShell, StateBlock, RouterLink, UserManagement],
  templateUrl: './administration.html',
})
export class Administration implements OnInit {
  private api = inject(InterventionApi);

  readonly state = signal<'loading' | 'ready' | 'empty' | 'error'>('loading');
  readonly teams = signal<TeamSummary[]>([]);
  readonly error = signal('');

  readonly tools = computed(() =>
    ADMIN_TOOLS.filter(tool => !tool.soon && tool.key !== 'keycloak').map((tool) => ({ ...tool, href: tool.key === 'thresholds' ? '/thresholds' : null })),
  );

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.state.set('loading');
    this.api.list().subscribe({
      next: (list) => {
        const teams = summarizeTeams(list);
        this.teams.set(teams);
        this.state.set(teams.length === 0 ? 'empty' : 'ready');
      },
      error: (err: unknown) => {
        this.error.set(describeHttpError(err, 'les équipes').message);
        this.state.set('error');
      },
    });
  }
}
