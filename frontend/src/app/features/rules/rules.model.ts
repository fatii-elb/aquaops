/** Modèle de l'API des règles de détection (detection-service, contrat C1). */

export type RuleType = 'THRESHOLD' | 'MULTI_CRITERIA' | 'SILENCE' | 'ASSET_STATE' | 'VARIATION' | 'BASELINE_DEVIATION';
export type Severity = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
export type Quantity = 'PRESSURE' | 'FLOW' | 'LEVEL';
export type Comparator = 'LT' | 'LTE' | 'GT' | 'GTE';
export type Aggregate = 'AVG' | 'MIN' | 'MAX' | 'LAST';
export type Operator = 'AND' | 'OR';
export type RuleScope = 'DEFAULT' | 'ZONE';

export interface RuleCondition {
  quantity: Quantity | null;
  comparator: Comparator | null;
  value: number | null;
  aggregate: Aggregate | null;
  windowSeconds: number | null;
  /** Persistance propre à la condition (facultative) : conservée telle quelle à l'enregistrement. */
  persistenceSeconds?: number | null;
  /** Nombre minimal de mesures dans la fenêtre (facultatif). */
  minimumSamples?: number | null;
}

export interface RuleSettings {
  operator: Operator | null;
  conditions: RuleCondition[] | null;
  windowSeconds: number | null;
  persistenceSeconds: number | null;
  cooldownSeconds: number | null;
  hysteresisPercent: number | null;
  minSensors: number | null;
  silenceSeconds: number | null;
  assetState: string | null;
}

export interface RuleView {
  id: number;
  code: string;
  name: string;
  description: string | null;
  type: RuleType;
  scope: RuleScope;
  zoneId: number | null;
  severity: Severity;
  enabled: boolean;
  version: number;
  settings: RuleSettings;
  createdAt: string;
  updatedAt: string;
  updatedBy: string | null;
}

/** Règle effective d'une zone : `inherited` quand c'est le modèle par défaut qui s'applique. */
export interface EffectiveRule {
  inherited: boolean;
  rule: RuleView;
}

export interface RulePage {
  content: RuleView[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface FieldChange {
  field: string;
  before: string;
  after: string;
}

export interface RuleSnapshot {
  code: string;
  name: string;
  description: string | null;
  type: RuleType;
  zoneId: number | null;
  severity: Severity;
  enabled: boolean;
  settings: RuleSettings;
}

export interface RuleVersion {
  version: number;
  changeType: 'CREATE' | 'UPDATE' | 'ENABLE' | 'DISABLE' | 'RESTORE';
  author: string;
  authorRole: string | null;
  reason: string;
  restoredFrom: number | null;
  createdAt: string;
  changes: FieldChange[];
  snapshot: RuleSnapshot;
}

export interface ServerFieldError {
  field: string;
  message: string;
}

export interface RuleQuery {
  zoneId?: number;
  scope?: 'DEFAULT' | 'ZONE';
  type?: RuleType;
  severity?: Severity;
  enabled?: boolean;
  q?: string;
  page: number;
  size: number;
}

export interface UpdateRuleBody {
  name: string;
  description: string | null;
  severity: Severity;
  settings: RuleSettings;
  expectedVersion: number;
  reason: string;
}

export interface CreateOverrideBody {
  sourceRuleId: number;
  zoneId: number;
  reason: string;
}

export interface ValidateRuleBody {
  type: RuleType;
  name: string;
  description: string | null;
  severity: Severity;
  settings: RuleSettings;
}

export const RULE_TYPE_LABELS: Record<RuleType, string> = {
  THRESHOLD: 'Seuil persistant',
  MULTI_CRITERIA: 'Multicritère',
  SILENCE: 'Silence',
  ASSET_STATE: "État d'actif",
  VARIATION: 'Variation',
  BASELINE_DEVIATION: 'Écart à la ligne de base',
};

export const SEVERITY_LABELS: Record<Severity, string> = {
  LOW: 'Faible',
  MEDIUM: 'Moyenne',
  HIGH: 'Élevée',
  CRITICAL: 'Critique',
};

export const QUANTITY_LABELS: Record<Quantity, string> = {
  PRESSURE: 'Pression (bar)',
  FLOW: 'Débit (m³/h)',
  LEVEL: 'Niveau (m)',
};

export const COMPARATOR_LABELS: Record<Comparator, string> = {
  LT: 'inférieur à',
  LTE: 'inférieur ou égal à',
  GT: 'supérieur à',
  GTE: 'supérieur ou égal à',
};

export const AGGREGATE_LABELS: Record<Aggregate, string> = {
  AVG: 'moyenne',
  MIN: 'minimum',
  MAX: 'maximum',
  LAST: 'dernière valeur',
};

export const RULE_TYPES = Object.keys(RULE_TYPE_LABELS) as RuleType[];
export const SEVERITIES = Object.keys(SEVERITY_LABELS) as Severity[];
export const QUANTITIES = Object.keys(QUANTITY_LABELS) as Quantity[];
export const COMPARATORS = Object.keys(COMPARATOR_LABELS) as Comparator[];
export const AGGREGATES = Object.keys(AGGREGATE_LABELS) as Aggregate[];
