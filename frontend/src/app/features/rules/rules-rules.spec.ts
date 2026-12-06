import { RuleSettings, RuleView } from './rules.model';
import { describeCondition, diffDraft, displayValue, fieldLabel, rightsFor, toDraft, toSettings, validateDraft } from './rules-rules';

const settings = (over: Partial<RuleSettings> = {}): RuleSettings => ({
  operator: 'AND',
  conditions: [
    { quantity: 'PRESSURE', comparator: 'LT', value: 2, aggregate: 'MAX', windowSeconds: 10 },
    { quantity: 'FLOW', comparator: 'GT', value: 40, aggregate: 'LAST', windowSeconds: 10 },
  ],
  windowSeconds: 10,
  persistenceSeconds: 10,
  cooldownSeconds: null,
  hysteresisPercent: null,
  minSensors: null,
  silenceSeconds: null,
  assetState: null,
  ...over,
});

const rule = (over: Partial<RuleView> = {}): RuleView => ({
  id: 1, code: 'LEAK_PROBABLE', name: 'Fuite probable', description: null, type: 'MULTI_CRITERIA', scope: 'ZONE', zoneId: 3,
  severity: 'CRITICAL', enabled: true, version: 1, settings: settings(), createdAt: '2027-01-05T10:00:00Z',
  updatedAt: '2027-01-05T10:00:00Z', updatedBy: 'sup1', ...over,
});

const roles = (...r: string[]) => (wanted: string[]) => wanted.some((x) => r.includes(x));

describe('rules-rules', () => {
  it('toDraft puis toSettings redonne les mêmes paramètres', () => {
    const r = rule();
    expect(toSettings(r.type, toDraft(r))).toEqual(r.settings);
  });

  it('toSettings ne garde que les champs du type (silence)', () => {
    const r = rule({ type: 'SILENCE', settings: settings({ conditions: null, operator: null, silenceSeconds: 30, persistenceSeconds: null, windowSeconds: null }) });
    const s = toSettings('SILENCE', toDraft(r));
    expect(s.silenceSeconds).toBe(30);
    expect(s.conditions).toBeNull();
    expect(s.windowSeconds).toBeNull();
  });

  it('diffDraft ne liste que les champs modifiés', () => {
    const r = rule();
    const d = toDraft(r);
    expect(diffDraft(r, d)).toEqual([]);
    d.persistenceSeconds = 25;
    d.conditions[1].value = 55;
    const diff = diffDraft(r, d);
    expect(diff.map((c) => c.field).sort()).toEqual(['settings.conditions[1].value', 'settings.persistenceSeconds']);
    expect(diff.find((c) => c.field === 'settings.persistenceSeconds')).toEqual({ field: 'settings.persistenceSeconds', before: '10', after: '25' });
  });

  it('validateDraft : motif, nom et valeurs obligatoires', () => {
    const r = rule();
    const d = toDraft(r);
    d.name = ' ';
    d.conditions[0].value = null;
    const errors = validateDraft(r.type, d, '');
    const fields = errors.map((e) => e.field);
    expect(fields).toContain('name');
    expect(fields).toContain('reason');
    expect(fields).toContain('settings.conditions[0].value');
    expect(validateDraft(r.type, toDraft(r), 'ok')).toEqual([]);
  });

  it('validateDraft : persistance > fenêtre et multicritère à une condition', () => {
    const r = rule();
    const d = toDraft(r);
    d.persistenceSeconds = 99;
    expect(validateDraft(r.type, d, 'x').map((e) => e.field)).toContain('settings.persistenceSeconds');
    d.persistenceSeconds = 10;
    d.conditions.pop();
    expect(validateDraft(r.type, d, 'x').map((e) => e.field)).toContain('settings.conditions');
  });

  it('libellés lisibles pour les champs et valeurs', () => {
    expect(fieldLabel('settings.persistenceSeconds')).toBe('Persistance (s)');
    expect(fieldLabel('settings.conditions[1].value')).toBe('Condition 2 : valeur');
    expect(displayValue('severity', 'CRITICAL')).toBe('Critique');
    expect(displayValue('enabled', 'false')).toBe('non');
    expect(displayValue('settings.conditions[0].comparator', 'LT')).toBe('inférieur à');
    expect(displayValue('settings.windowSeconds', '')).toBe('—');
  });

  describe('rightsFor', () => {
    it('opérateur : lecture seule', () => {
      const r = rightsFor(rule(), false, roles('operateur'));
      expect(r.canEdit).toBe(false);
      expect(r.canOverride).toBe(false);
      expect(r.readOnlyReason).toContain('Lecture seule');
    });

    it('superviseur : modifie une surcharge, pas un modèle', () => {
      expect(rightsFor(rule(), false, roles('superviseur')).canEdit).toBe(true);
      const model = rightsFor(rule({ scope: 'DEFAULT', zoneId: null }), false, roles('superviseur'));
      expect(model.canEdit).toBe(false);
      expect(model.readOnlyReason).toContain('administrateur');
    });

    it('administrateur : modifie un modèle par défaut', () => {
      expect(rightsFor(rule({ scope: 'DEFAULT', zoneId: null }), false, roles('administrateur')).canEdit).toBe(true);
    });

    it('règle héritée : surcharge possible, pas de modification directe', () => {
      const r = rightsFor(rule({ scope: 'DEFAULT', zoneId: null }), true, roles('superviseur'));
      expect(r.canEdit).toBe(false);
      expect(r.canOverride).toBe(true);
    });
  });

  it('conserve et décrit la persistance et les mesures minimales propres à une condition', () => {
    const c = { quantity: 'PRESSURE' as const, comparator: 'LT' as const, value: 2, aggregate: 'LAST' as const, windowSeconds: 30, persistenceSeconds: 10, minimumSamples: 2 };
    const r = rule({ settings: settings({ conditions: [c, { ...c, quantity: 'FLOW' as const, comparator: 'GT' as const, persistenceSeconds: null, minimumSamples: null }] }) });
    expect(toSettings(r.type, toDraft(r)).conditions?.[0]).toEqual(c);
    expect(describeCondition(c)).toContain('pendant 10 s');
    expect(describeCondition(c)).toContain('au moins 2 mesures');
    expect(describeCondition({ ...c, persistenceSeconds: null, minimumSamples: null })).not.toContain('pendant');
  });
});
