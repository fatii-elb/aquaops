import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';
import { AppShell } from '../../core/layout/app-shell';
import { AuthService } from '../../core/auth.service';
import { Pagination } from '../../shared/pagination/pagination';
import { StateBlock } from '../../shared/state-block/state-block';
import { describeHttpError } from '../../shared/http-errors';
import { formatDateTime } from '../incidents/incident-rules';
import { ZoneNames } from '../incidents/zone-names';
import { RulesApi } from './rules-api';
import {
  AGGREGATES,
  AGGREGATE_LABELS,
  COMPARATORS,
  COMPARATOR_LABELS,
  EffectiveRule,
  FieldChange,
  QUANTITIES,
  QUANTITY_LABELS,
  RULE_TYPES,
  RULE_TYPE_LABELS,
  RuleQuery,
  RuleVersion,
  RuleView,
  SEVERITIES,
  SEVERITY_LABELS,
  ServerFieldError,
} from './rules.model';
import {
  RuleDraft,
  RuleRights,
  SINGLE_CONDITION_TYPES,
  describeCondition,
  diffDraft,
  displayValue,
  fieldLabel,
  hasConditions,
  newCondition,
  rightsFor,
  toDraft,
  toSettings,
  validateDraft,
} from './rules-rules';

interface RuleRow {
  rule: RuleView;
  /** Vrai : modèle par défaut affiché pour une zone qui n'a pas de surcharge. */
  inherited: boolean;
}

type Tab = 'params' | 'history';

/**
 * Page « Règles de détection » : liste de toutes les règles, vue par zone (règles effectives, héritées ou
 * surchargées), modification avec motif obligatoire et confirmation avant/après, activation, historique et
 * restauration. Toute action appelle l'API réelle ; le serveur reste seul juge des droits.
 */
@Component({
  selector: 'app-rules-page',
  imports: [FormsModule, AppShell, Pagination, StateBlock],
  templateUrl: './rules-page.html',
  host: { class: 'block' },
})
export class RulesPage implements OnInit {
  private api = inject(RulesApi);
  private auth = inject(AuthService);
  private route = inject(ActivatedRoute);
  protected readonly zoneNames = inject(ZoneNames);

  /* ---- liste ---- */
  /** « all », « default » ou « zone:N ». */
  protected readonly view = signal('default');
  protected readonly rows = signal<RuleRow[]>([]);
  protected readonly page = signal(0);
  protected readonly size = signal(20);
  protected readonly total = signal(0);
  protected readonly loading = signal(false);
  protected readonly loaded = signal(false);
  protected readonly error = signal<{ message: string; retryable: boolean } | null>(null);

  q = '';
  type: string = '';
  severity: string = '';
  state: string = '';

  /* ---- panneau de détail ---- */
  protected readonly selected = signal<RuleRow | null>(null);
  protected readonly tab = signal<Tab>('params');
  protected draft: RuleDraft | null = null;
  reason = '';
  protected readonly mode = signal<'edit' | 'confirm'>('edit');
  protected readonly changes = signal<FieldChange[]>([]);
  protected readonly fieldErrors = signal<ServerFieldError[]>([]);
  protected readonly busy = signal(false);
  protected readonly message = signal<string | null>(null);
  protected readonly panelError = signal<string | null>(null);
  protected readonly conflict = signal(false);
  overrideReason = '';
  protected readonly overrideOpen = signal(false);
  toggleReason = '';
  protected readonly toggleOpen = signal(false);

  /* ---- historique ---- */
  protected readonly history = signal<RuleVersion[]>([]);
  protected readonly historyLoading = signal(false);
  protected readonly historyError = signal<string | null>(null);
  protected readonly restoreTarget = signal<number | null>(null);
  restoreReason = '';

  protected readonly ruleTypes = RULE_TYPES;
  protected readonly severities = SEVERITIES;
  protected readonly quantities = QUANTITIES;
  protected readonly comparators = COMPARATORS;
  protected readonly aggregates = AGGREGATES;
  protected readonly typeLabels = RULE_TYPE_LABELS;
  protected readonly severityLabels = SEVERITY_LABELS;
  protected readonly quantityLabels = QUANTITY_LABELS;
  protected readonly comparatorLabels = COMPARATOR_LABELS;
  protected readonly aggregateLabels = AGGREGATE_LABELS;
  protected readonly formatDateTime = formatDateTime;
  protected readonly fieldLabel = fieldLabel;
  protected readonly displayValue = displayValue;
  protected readonly describeCondition = describeCondition;

  private requestId = 0;

  /** Vue d'une zone : on affiche les règles effectives (héritées ou surchargées). */
  protected readonly zoneId = computed(() => {
    const v = this.view();
    return v.startsWith('zone:') ? Number(v.slice(5)) : null;
  });

  protected readonly rights = computed<RuleRights | null>(() => {
    const row = this.selected();
    return row ? rightsFor(row.rule, row.inherited, (roles) => this.auth.hasAnyRole(roles)) : null;
  });

  protected readonly isWriter = this.auth.hasAnyRole(['superviseur', 'administrateur']);

  /** Vue d'une zone : l'API des règles effectives ne filtre pas, les filtres sont appliqués ici. */
  protected visibleRows(): RuleRow[] {
    const all = this.rows();
    if (this.zoneId() == null) return all;
    const text = this.q.trim().toLowerCase();
    return all.filter(
      ({ rule }) =>
        (!this.type || rule.type === this.type) &&
        (!this.severity || rule.severity === this.severity) &&
        (!this.state || String(rule.enabled) === this.state) &&
        (!text || rule.name.toLowerCase().includes(text) || rule.code.toLowerCase().includes(text)),
    );
  }

  ngOnInit(): void {
    this.zoneNames.load();
    this.load(0);
    this.openFromLink();
  }

  /** Lien depuis le journal d'audit (/rules?rule=ID) : ouvre directement la règle. */
  private openFromLink(): void {
    const raw = this.route.snapshot.queryParamMap.get('rule');
    if (!raw || !/^\d+$/.test(raw)) return;
    this.api.get(Number(raw)).subscribe({
      next: (rule) => this.open({ rule, inherited: false }),
      error: (err: unknown) => {
        const info = describeHttpError(err, 'cette règle');
        this.error.set({ message: info.message, retryable: false });
      },
    });
  }

  /* ------------------------------ liste ------------------------------ */

  protected changeView(value: string): void {
    this.view.set(value);
    this.closePanel();
    this.load(0);
  }

  protected applyFilters(): void {
    this.load(0);
  }

  protected resetFilters(): void {
    this.q = '';
    this.type = '';
    this.severity = '';
    this.state = '';
    this.load(0);
  }

  protected changePage(page: number): void {
    this.load(page);
  }

  protected changeSize(size: number): void {
    this.size.set(size);
    this.load(0);
  }

  protected retry(): void {
    this.load(this.page());
  }

  protected load(page: number): void {
    const id = ++this.requestId;
    this.loading.set(true);
    this.error.set(null);
    const zone = this.zoneId();
    if (zone != null) {
      this.api.effective(zone).subscribe({
        next: (list: EffectiveRule[]) => {
          if (id !== this.requestId) return;
          this.rows.set(list.map((e) => ({ rule: e.rule, inherited: e.inherited })));
          this.page.set(0);
          this.total.set(list.length);
          this.finishLoad();
        },
        error: (err: unknown) => this.failLoad(id, err),
      });
      return;
    }
    const query: RuleQuery = { page, size: this.size() };
    if (this.view() === 'default') query.scope = 'DEFAULT';
    if (this.q.trim()) query.q = this.q.trim();
    if (this.type) query.type = this.type as RuleQuery['type'];
    if (this.severity) query.severity = this.severity as RuleQuery['severity'];
    if (this.state) query.enabled = this.state === 'true';
    this.api.list(query).subscribe({
      next: (result) => {
        if (id !== this.requestId) return;
        this.rows.set(result.content.map((rule) => ({ rule, inherited: false })));
        this.page.set(result.page);
        this.total.set(result.totalElements);
        this.finishLoad();
      },
      error: (err: unknown) => this.failLoad(id, err),
    });
  }

  private finishLoad(): void {
    this.loading.set(false);
    this.loaded.set(true);
    // Garde le panneau à jour avec la dernière version de la règle ouverte.
    const open = this.selected();
    if (open) {
      const fresh = this.rows().find((r) => r.rule.code === open.rule.code && r.rule.zoneId === open.rule.zoneId);
      if (fresh && fresh.rule.version !== open.rule.version && this.mode() === 'edit' && !this.isDirty()) {
        this.open(fresh);
      }
    }
  }

  private failLoad(id: number, err: unknown): void {
    if (id !== this.requestId) return;
    this.rows.set([]);
    this.total.set(0);
    const info = describeHttpError(err, 'les règles de détection');
    this.error.set({ message: info.message, retryable: info.retryable });
    this.loading.set(false);
    this.loaded.set(true);
  }

  protected scopeLabel(row: RuleRow): string {
    if (row.inherited) return 'Héritée';
    if (row.rule.scope === 'DEFAULT') return 'Modèle par défaut';
    return this.zoneId() != null ? 'Surchargée' : this.zoneNames.name(row.rule.zoneId ?? 0);
  }

  protected severityClass(s: string): string {
    return s === 'CRITICAL'
      ? 'bg-error text-on-error'
      : s === 'HIGH'
        ? 'bg-error-container text-on-error-container'
        : s === 'MEDIUM'
          ? 'bg-tertiary-container text-on-tertiary-container'
          : 'bg-surface-container-high text-on-surface';
  }

  /* --------------------------- panneau de détail --------------------------- */

  protected open(row: RuleRow): void {
    this.selected.set(row);
    this.draft = toDraft(row.rule);
    this.reason = '';
    this.mode.set('edit');
    this.changes.set([]);
    this.fieldErrors.set([]);
    this.panelError.set(null);
    this.message.set(null);
    this.conflict.set(false);
    this.overrideOpen.set(false);
    this.toggleOpen.set(false);
    this.restoreTarget.set(null);
    this.tab.set('params');
    this.history.set([]);
  }

  protected closePanel(): void {
    this.selected.set(null);
    this.draft = null;
  }

  protected isDirty(): boolean {
    const row = this.selected();
    return !!row && !!this.draft && diffDraft(row.rule, this.draft).length > 0;
  }

  protected isSingle(): boolean {
    const row = this.selected();
    return !!row && SINGLE_CONDITION_TYPES.includes(row.rule.type);
  }

  protected showConditions(): boolean {
    const row = this.selected();
    return !!row && hasConditions(row.rule.type);
  }

  protected addCondition(): void {
    this.draft?.conditions.push(newCondition());
  }

  protected removeCondition(index: number): void {
    this.draft?.conditions.splice(index, 1);
  }

  protected errorFor(path: string): string | null {
    return this.fieldErrors().find((e) => e.field === path)?.message ?? null;
  }

  /** Erreurs sans champ affiché dans le formulaire (liste de synthèse). */
  protected summaryErrors(): ServerFieldError[] {
    return this.fieldErrors();
  }

  /** Étape 1 : contrôles locaux, validation par le serveur (bornes de sûreté), puis résumé avant/après à confirmer. */
  protected review(): void {
    const row = this.selected();
    const draft = this.draft;
    if (!row || !draft || this.busy()) return;
    this.panelError.set(null);
    this.message.set(null);
    const local = validateDraft(row.rule.type, draft, this.reason);
    const diff = diffDraft(row.rule, draft);
    if (diff.length === 0) {
      this.fieldErrors.set(local);
      this.panelError.set('Aucune modification à enregistrer.');
      return;
    }
    if (local.length > 0) {
      this.fieldErrors.set(local);
      return;
    }
    this.busy.set(true);
    this.api
      .validate({
        type: row.rule.type,
        name: draft.name.trim(),
        description: draft.description,
        severity: draft.severity,
        settings: toSettings(row.rule.type, draft),
      })
      .subscribe({
        next: (result) => {
          this.busy.set(false);
          this.fieldErrors.set(result.errors);
          if (result.valid) {
            this.changes.set(diff);
            this.mode.set('confirm');
          }
        },
        error: (err: unknown) => {
          this.busy.set(false);
          this.panelError.set(this.actionMessage(err, 'la validation'));
        },
      });
  }

  protected backToEdit(): void {
    this.mode.set('edit');
  }

  /** Étape 2 : enregistrement. Un conflit de version (409) n'écrase rien. */
  protected confirmSave(): void {
    const row = this.selected();
    const draft = this.draft;
    if (!row || !draft || this.busy()) return;
    this.busy.set(true);
    this.panelError.set(null);
    this.api
      .update(row.rule.id, {
        name: draft.name.trim(),
        description: draft.description.trim() === '' ? null : draft.description,
        severity: draft.severity,
        settings: toSettings(row.rule.type, draft),
        expectedVersion: row.rule.version,
        reason: this.reason.trim(),
      })
      .subscribe({
        next: (rule) => this.saved(rule, `Règle enregistrée (version ${rule.version}). Le moteur la prend en compte sous 30 s.`),
        error: (err: unknown) => this.writeFailed(err, "L'enregistrement"),
      });
  }

  protected askToggle(): void {
    this.toggleReason = '';
    this.panelError.set(null);
    this.toggleOpen.set(true);
  }

  protected cancelToggle(): void {
    this.toggleOpen.set(false);
  }

  protected confirmToggle(): void {
    const row = this.selected();
    if (!row || this.busy()) return;
    if (!this.toggleReason.trim()) {
      this.panelError.set('Le motif est obligatoire.');
      return;
    }
    const enabled = !row.rule.enabled;
    this.busy.set(true);
    this.panelError.set(null);
    this.api.setEnabled(row.rule.id, enabled, row.rule.version, this.toggleReason.trim()).subscribe({
      next: (rule) => this.saved(rule, enabled ? 'Règle activée.' : 'Règle désactivée : plus aucune anomalie ne sera créée par cette règle.'),
      error: (err: unknown) => this.writeFailed(err, enabled ? "L'activation" : 'La désactivation'),
    });
  }

  protected askOverride(): void {
    this.overrideReason = '';
    this.panelError.set(null);
    this.overrideOpen.set(true);
  }

  protected cancelOverride(): void {
    this.overrideOpen.set(false);
  }

  protected confirmOverride(): void {
    const row = this.selected();
    const zone = this.zoneId();
    if (!row || zone == null || this.busy()) return;
    if (!this.overrideReason.trim()) {
      this.panelError.set('Le motif est obligatoire.');
      return;
    }
    this.busy.set(true);
    this.panelError.set(null);
    this.api.createOverride({ sourceRuleId: row.rule.id, zoneId: zone, reason: this.overrideReason.trim() }).subscribe({
      next: (rule) => {
        this.busy.set(false);
        this.load(0);
        this.open({ rule, inherited: false });
        this.message.set(`Surcharge créée pour ${this.zoneNames.name(zone)}. Vous pouvez maintenant la modifier.`);
      },
      error: (err: unknown) => this.writeFailed(err, 'La création de la surcharge'),
    });
  }

  /** Recharge la règle après un conflit : le brouillon local est remplacé par la version du serveur. */
  protected reloadAfterConflict(): void {
    const row = this.selected();
    if (!row) return;
    this.api.get(row.rule.id).subscribe({
      next: (rule) => {
        this.load(this.page());
        this.open({ rule, inherited: row.inherited });
      },
      error: (err: unknown) => this.panelError.set(this.actionMessage(err, 'le rechargement')),
    });
  }

  private saved(rule: RuleView, text: string): void {
    this.busy.set(false);
    this.open({ rule, inherited: false });
    this.message.set(text);
    this.load(this.page());
  }

  private writeFailed(err: unknown, action: string): void {
    this.busy.set(false);
    const e = err as { status?: number; error?: { code?: string; message?: string; errors?: ServerFieldError[] } };
    if (e?.status === 409 && e.error?.code === 'VERSION_CONFLICT') {
      this.conflict.set(true);
      this.mode.set('edit');
      this.panelError.set(e.error.message ?? 'La règle a été modifiée entre-temps.');
      return;
    }
    if (e?.status === 409) {
      this.panelError.set(e.error?.message ?? 'Cette règle existe déjà pour cette zone.');
      return;
    }
    if (e?.status === 400 && Array.isArray(e.error?.errors)) {
      this.mode.set('edit');
      this.fieldErrors.set(e.error.errors);
      this.panelError.set('Certaines valeurs sont refusées par le serveur : corrigez-les puis réessayez.');
      return;
    }
    if (e?.status === 403) {
      this.panelError.set(e.error?.message ?? 'Action refusée : votre rôle ne permet pas cette opération.');
      return;
    }
    this.panelError.set(`${action} a échoué. Réessayez dans un instant.`);
  }

  private actionMessage(err: unknown, subject: string): string {
    return describeHttpError(err, subject).message;
  }

  /* ------------------------------ historique ------------------------------ */

  protected showHistory(): void {
    this.tab.set('history');
    this.loadHistory();
  }

  protected showParams(): void {
    this.tab.set('params');
  }

  protected loadHistory(): void {
    const row = this.selected();
    if (!row) return;
    this.historyLoading.set(true);
    this.historyError.set(null);
    this.api.history(row.rule.id).subscribe({
      next: (list) => {
        this.history.set(list);
        this.historyLoading.set(false);
      },
      error: (err: unknown) => {
        this.historyLoading.set(false);
        this.historyError.set(describeHttpError(err, "l'historique").message);
      },
    });
  }

  protected askRestore(version: number): void {
    this.restoreReason = '';
    this.restoreTarget.set(version);
    this.panelError.set(null);
  }

  protected cancelRestore(): void {
    this.restoreTarget.set(null);
  }

  protected confirmRestore(): void {
    const row = this.selected();
    const target = this.restoreTarget();
    if (!row || target == null || this.busy()) return;
    if (!this.restoreReason.trim()) {
      this.panelError.set('Le motif est obligatoire.');
      return;
    }
    this.busy.set(true);
    this.panelError.set(null);
    this.api.restore(row.rule.id, target, row.rule.version, this.restoreReason.trim()).subscribe({
      next: (rule) => {
        this.saved(rule, `Version ${target} restaurée : nouvelle version ${rule.version} créée.`);
        this.showHistory();
      },
      error: (err: unknown) => this.writeFailed(err, 'La restauration'),
    });
  }
}
