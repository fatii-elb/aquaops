import {
  AGGREGATE_LABELS,
  Aggregate,
  COMPARATOR_LABELS,
  Comparator,
  FieldChange,
  Operator,
  QUANTITY_LABELS,
  Quantity,
  RuleCondition,
  RuleSettings,
  RuleType,
  RuleView,
  SEVERITY_LABELS,
  Severity,
  ServerFieldError,
} from './rules.model';

/** Règles pures de la page Règles : brouillon de formulaire, validation côté client, différences, droits. */

/** Valeurs modifiables dans le formulaire. */
export interface RuleDraft {
  name: string;
  description: string;
  severity: Severity;
  operator: Operator | null;
  conditions: RuleCondition[];
  windowSeconds: number | null;
  persistenceSeconds: number | null;
  cooldownSeconds: number | null;
  hysteresisPercent: number | null;
  minSensors: number | null;
  silenceSeconds: number | null;
  assetState: string | null;
}

/** Types dont on ne modifie qu'une condition, et ceux qui en ont plusieurs. */
export const SINGLE_CONDITION_TYPES: RuleType[] = ['THRESHOLD', 'VARIATION', 'BASELINE_DEVIATION'];

export function hasConditions(type: RuleType): boolean {
  return type === 'THRESHOLD' || type === 'MULTI_CRITERIA' || type === 'VARIATION' || type === 'BASELINE_DEVIATION';
}

export function newCondition(): RuleCondition {
  return { quantity: 'PRESSURE', comparator: 'LT', value: null, aggregate: 'AVG', windowSeconds: null };
}

export function toDraft(rule: RuleView): RuleDraft {
  const s = rule.settings;
  return {
    name: rule.name,
    description: rule.description ?? '',
    severity: rule.severity,
    operator: s.operator,
    conditions: (s.conditions ?? []).map((c) => ({ ...c })),
    windowSeconds: s.windowSeconds,
    persistenceSeconds: s.persistenceSeconds,
    cooldownSeconds: s.cooldownSeconds,
    hysteresisPercent: s.hysteresisPercent,
    minSensors: s.minSensors,
    silenceSeconds: s.silenceSeconds,
    assetState: s.assetState,
  };
}

/** Paramètres envoyés au serveur : seuls les champs utiles au type de règle, les autres restent nuls. */
export function toSettings(type: RuleType, d: RuleDraft): RuleSettings {
  const base: RuleSettings = {
    operator: null,
    conditions: null,
    windowSeconds: null,
    persistenceSeconds: null,
    cooldownSeconds: null,
    hysteresisPercent: null,
    minSensors: null,
    silenceSeconds: null,
    assetState: null,
  };
  if (hasConditions(type)) {
    base.conditions = d.conditions.map((c) => ({ ...c }));
    base.operator = type === 'MULTI_CRITERIA' ? d.operator : null;
    base.windowSeconds = d.windowSeconds;
    base.cooldownSeconds = d.cooldownSeconds;
    base.hysteresisPercent = d.hysteresisPercent;
    base.minSensors = d.minSensors;
    if (type !== 'VARIATION') base.persistenceSeconds = d.persistenceSeconds;
  }
  if (type === 'SILENCE') {
    base.silenceSeconds = d.silenceSeconds;
    base.cooldownSeconds = d.cooldownSeconds;
  }
  if (type === 'ASSET_STATE') {
    base.assetState = d.assetState;
    base.persistenceSeconds = d.persistenceSeconds;
    base.cooldownSeconds = d.cooldownSeconds;
  }
  return base;
}

const finite = (n: number | null): n is number => typeof n === 'number' && Number.isFinite(n);

/** Contrôles évidents avant l'appel au serveur (le serveur applique en plus les bornes de sûreté). */
export function validateDraft(type: RuleType, d: RuleDraft, reason: string): ServerFieldError[] {
  const errors: ServerFieldError[] = [];
  if (!d.name.trim()) errors.push({ field: 'name', message: 'Le nom est obligatoire.' });
  if (!reason.trim()) errors.push({ field: 'reason', message: 'Le motif de la modification est obligatoire.' });
  const duration = (field: string, v: number | null, label: string, min = 0): void => {
    if (v != null && (!finite(v) || v < min)) errors.push({ field, message: `${label} doit être un nombre supérieur ou égal à ${min}.` });
  };
  duration('settings.windowSeconds', d.windowSeconds, 'La fenêtre', 1);
  duration('settings.persistenceSeconds', d.persistenceSeconds, 'La persistance');
  duration('settings.cooldownSeconds', d.cooldownSeconds, 'Le refroidissement');
  if (hasConditions(type)) {
    if (type === 'MULTI_CRITERIA' && d.conditions.length < 2) errors.push({ field: 'settings.conditions', message: 'Au moins deux conditions sont nécessaires.' });
    if (type === 'MULTI_CRITERIA' && !d.operator) errors.push({ field: 'settings.operator', message: "Choisissez l'opérateur ET / OU." });
    if (SINGLE_CONDITION_TYPES.includes(type) && d.conditions.length !== 1) errors.push({ field: 'settings.conditions', message: 'Une seule condition est attendue.' });
    d.conditions.forEach((c, i) => {
      if (!finite(c.value)) errors.push({ field: `settings.conditions[${i}].value`, message: 'La valeur est obligatoire (nombre).' });
      if (type === 'MULTI_CRITERIA' && !finite(c.windowSeconds)) errors.push({ field: `settings.conditions[${i}].windowSeconds`, message: 'La fenêtre est obligatoire.' });
    });
    if (type !== 'VARIATION' && !finite(d.persistenceSeconds)) errors.push({ field: 'settings.persistenceSeconds', message: 'La persistance est obligatoire.' });
    if (finite(d.windowSeconds) && finite(d.persistenceSeconds) && d.persistenceSeconds > d.windowSeconds) {
      errors.push({ field: 'settings.persistenceSeconds', message: 'La persistance ne peut pas dépasser la fenêtre.' });
    }
  }
  if (type === 'SILENCE' && !finite(d.silenceSeconds)) errors.push({ field: 'settings.silenceSeconds', message: 'La durée de silence est obligatoire.' });
  if (type === 'ASSET_STATE' && !d.assetState) errors.push({ field: 'settings.assetState', message: "L'état surveillé est obligatoire." });
  return errors;
}

/* ------------------------------ libellés ------------------------------ */

const FIELD_LABELS: Record<string, string> = {
  name: 'Nom',
  description: 'Description',
  severity: 'Criticité',
  enabled: 'Activée',
  'settings.operator': 'Opérateur',
  'settings.windowSeconds': 'Fenêtre (s)',
  'settings.persistenceSeconds': 'Persistance (s)',
  'settings.cooldownSeconds': 'Refroidissement (s)',
  'settings.hysteresisPercent': 'Hystérésis (%)',
  'settings.minSensors': 'Quorum de capteurs',
  'settings.silenceSeconds': 'Durée de silence (s)',
  'settings.assetState': 'État surveillé',
  'settings.conditions.count': 'Nombre de conditions',
};

const CONDITION_FIELD_LABELS: Record<string, string> = {
  quantity: 'grandeur',
  comparator: 'comparateur',
  value: 'valeur',
  aggregate: 'agrégat',
  windowSeconds: 'fenêtre (s)',
  persistenceSeconds: 'persistance (s)',
  minimumSamples: 'mesures minimales',
};

/** Libellé lisible d'un chemin de champ renvoyé par le serveur, par exemple settings.conditions[1].value. */
export function fieldLabel(path: string): string {
  if (FIELD_LABELS[path]) return FIELD_LABELS[path];
  const m = /^settings\.conditions\[(\d+)\]\.(\w+)$/.exec(path);
  if (m) return `Condition ${Number(m[1]) + 1} : ${CONDITION_FIELD_LABELS[m[2]] ?? m[2]}`;
  return path;
}

/** Valeur lisible : traduit les codes (LT, AVG, CRITICAL, true...) ; vide devient « — ». */
export function displayValue(path: string, raw: string): string {
  if (raw === '') return '—';
  if (path === 'enabled') return raw === 'true' ? 'oui' : 'non';
  if (path === 'severity') return SEVERITY_LABELS[raw as Severity] ?? raw;
  if (path.endsWith('.comparator')) return COMPARATOR_LABELS[raw as Comparator] ?? raw;
  if (path.endsWith('.aggregate')) return AGGREGATE_LABELS[raw as Aggregate] ?? raw;
  if (path.endsWith('.quantity')) return QUANTITY_LABELS[raw as Quantity] ?? raw;
  if (path === 'settings.operator') return raw === 'AND' ? 'ET' : raw === 'OR' ? 'OU' : raw;
  return raw;
}

/** Résumé d'une condition : « maximum de Pression (bar) inférieur à 2 sur 10 s ». */
export function describeCondition(c: RuleCondition): string {
  const agg = c.aggregate ? AGGREGATE_LABELS[c.aggregate] : AGGREGATE_LABELS.AVG;
  const q = c.quantity ? QUANTITY_LABELS[c.quantity] : '?';
  const cmp = c.comparator ? COMPARATOR_LABELS[c.comparator] : '?';
  const win = c.windowSeconds != null ? ` sur ${c.windowSeconds} s` : '';
  const hold = c.persistenceSeconds ? ` pendant ${c.persistenceSeconds} s` : '';
  const samples = c.minimumSamples && c.minimumSamples > 1 ? ` (au moins ${c.minimumSamples} mesures)` : '';
  return `${agg} de ${q} ${cmp} ${c.value ?? '?'}${win}${hold}${samples}`;
}

/* ----------------------- différences avant / après ----------------------- */

function flatten(name: string, description: string, severity: string, enabled: boolean, s: RuleSettings): Map<string, string> {
  const m = new Map<string, string>();
  const put = (k: string, v: unknown): void => void m.set(k, v == null ? '' : String(v));
  put('name', name);
  put('description', description);
  put('severity', severity);
  put('enabled', enabled);
  put('settings.operator', s.operator);
  put('settings.windowSeconds', s.windowSeconds);
  put('settings.persistenceSeconds', s.persistenceSeconds);
  put('settings.cooldownSeconds', s.cooldownSeconds);
  put('settings.hysteresisPercent', s.hysteresisPercent);
  put('settings.minSensors', s.minSensors);
  put('settings.silenceSeconds', s.silenceSeconds);
  put('settings.assetState', s.assetState);
  const conditions = s.conditions ?? [];
  put('settings.conditions.count', conditions.length);
  conditions.forEach((c, i) => {
    const p = `settings.conditions[${i}].`;
    put(p + 'quantity', c.quantity);
    put(p + 'comparator', c.comparator);
    put(p + 'value', c.value);
    put(p + 'aggregate', c.aggregate);
    put(p + 'windowSeconds', c.windowSeconds);
    put(p + 'persistenceSeconds', c.persistenceSeconds);
    put(p + 'minimumSamples', c.minimumSamples);
  });
  return m;
}

/** Différences entre la règle enregistrée et le brouillon : même présentation que l'historique du serveur. */
export function diffDraft(rule: RuleView, draft: RuleDraft): FieldChange[] {
  const before = flatten(rule.name, rule.description ?? '', rule.severity, rule.enabled, rule.settings);
  const after = flatten(draft.name.trim(), draft.description, draft.severity, rule.enabled, toSettings(rule.type, draft));
  const keys = new Set([...before.keys(), ...after.keys()]);
  const changes: FieldChange[] = [];
  for (const key of keys) {
    const a = before.get(key) ?? '';
    const b = after.get(key) ?? '';
    if (a !== b) changes.push({ field: key, before: a, after: b });
  }
  return changes;
}

/* -------------------------------- droits -------------------------------- */

export interface RuleRights {
  /** Peut modifier cette règle (le serveur reste seul juge). */
  canEdit: boolean;
  /** Peut créer une surcharge de zone à partir d'un modèle. */
  canOverride: boolean;
  /** Texte expliquant pourquoi l'édition est impossible. */
  readOnlyReason: string | null;
}

/**
 * Opérateur : lecture seule. Superviseur et administrateur : écriture sur les surcharges de zone.
 * Modèle par défaut : administrateur seul.
 */
export function rightsFor(rule: RuleView, inherited: boolean, hasRole: (roles: string[]) => boolean): RuleRights {
  const writer = hasRole(['superviseur', 'administrateur']);
  const admin = hasRole(['administrateur']);
  if (!writer) {
    return { canEdit: false, canOverride: false, readOnlyReason: 'Lecture seule : votre rôle ne permet pas de modifier les règles.' };
  }
  if (inherited) {
    return { canEdit: false, canOverride: true, readOnlyReason: 'Règle héritée du modèle par défaut : créez une surcharge pour cette zone afin de la modifier.' };
  }
  if (rule.scope === 'DEFAULT' && !admin) {
    return {
      canEdit: false,
      canOverride: false,
      readOnlyReason: 'Modèle par défaut : seul un administrateur peut le modifier. Sélectionnez une zone pour créer une surcharge.',
    };
  }
  return { canEdit: true, canOverride: false, readOnlyReason: null };
}
