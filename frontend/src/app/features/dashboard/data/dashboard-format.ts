import { SeriesPoint, ZoneState } from './dashboard.model';

/** Libellés et mises en forme du Dashboard (fonctions pures, testées). */

export const SEVERITY_LABELS: Record<string, string> = {
  CRITICAL: 'Critique',
  HIGH: 'Haute',
  MEDIUM: 'Moyenne',
  LOW: 'Basse',
};

export const TYPE_LABELS: Record<string, string> = {
  LEAK_SUSPECTED: 'Fuite suspectée',
  PUMP_FAULT: 'Pompe en défaut',
  SENSOR_SILENT: 'Capteur silencieux',
  LOW_LEVEL: 'Niveau bas',
};

export const STATUS_LABELS: Record<string, string> = {
  OPEN: 'Ouvert',
  CONFIRMED: 'Confirmé',
  ASSIGNED: 'Affecté',
  IN_PROGRESS: 'En cours',
  RESOLVED: 'Résolu',
  CLOSED: 'Clos',
};

export const ZONE_STATE_LABELS: Record<ZoneState, string> = {
  NORMAL: 'Normal',
  ALERTE: 'Alerte',
  CRITIQUE: 'Critique',
  INCONNU: 'Inconnu',
};

export function typeLabel(type: string): string {
  return TYPE_LABELS[type] ?? type;
}

/** Durée lisible : 45 s, 12 min, 1 h 05, 2 j 3 h. null : « — ». */
export function formatDuration(seconds: number | null | undefined): string {
  if (seconds === null || seconds === undefined || !Number.isFinite(seconds)) return '—';
  const s = Math.max(0, Math.round(seconds));
  if (s < 60) return `${s} s`;
  if (s < 3600) return `${Math.round(s / 60)} min`;
  if (s < 86_400) {
    const h = Math.floor(s / 3600);
    const m = Math.round((s % 3600) / 60);
    return m === 0 ? `${h} h` : `${h} h ${String(m).padStart(2, '0')}`;
  }
  const d = Math.floor(s / 86_400);
  const h = Math.round((s % 86_400) / 3600);
  return h === 0 ? `${d} j` : `${d} j ${h} h`;
}

export function formatCount(n: number | null | undefined): string {
  return n === null || n === undefined ? '—' : String(n);
}

export interface Bar {
  key: string;
  label: string;
  value: number;
  /** Largeur relative (0 à 100) par rapport à la plus grande valeur. */
  percent: number;
}

/** Barres horizontales triées dans l'ordre donné (ou par valeur décroissante si aucun ordre). */
export function bars(
  counts: Record<string, number> | null | undefined,
  labels: Record<string, string>,
  order?: string[],
): Bar[] {
  if (!counts) return [];
  const keys = order
    ? order.filter((k) => k in counts)
    : Object.keys(counts).sort((a, b) => counts[b] - counts[a]);
  const max = Math.max(0, ...keys.map((k) => counts[k]));
  return keys.map((k) => ({
    key: k,
    label: labels[k] ?? k,
    value: counts[k],
    percent: max === 0 ? 0 : Math.round((counts[k] / max) * 100),
  }));
}

export const CHART_W = 600;
export const CHART_H = 180;
const PAD = { left: 40, right: 12, top: 10, bottom: 22 };

export interface LineChart {
  line: string;
  band: string;
  dots: { x: number; y: number; point: SeriesPoint }[];
  yTicks: { y: number; label: string }[];
  min: number | null;
  max: number | null;
}

/**
 * Courbe d'une série agrégée : moyenne (ligne) et étendue min-max (bande). Un seul axe vertical.
 * Les abscisses suivent le temps réel (from..to), pas l'index du point : un trou reste visible.
 */
export function lineChart(points: SeriesPoint[], from: string, to: string): LineChart {
  if (points.length === 0)
    return { line: '', band: '', dots: [], yTicks: [], min: null, max: null };
  const t0 = Date.parse(from);
  const t1 = Math.max(Date.parse(to), t0 + 1);
  let lo = Math.min(...points.map((p) => p.min));
  let hi = Math.max(...points.map((p) => p.max));
  if (hi === lo) {
    hi += 1;
    lo -= 1;
  }
  const x = (t: string) =>
    PAD.left + ((Date.parse(t) - t0) / (t1 - t0)) * (CHART_W - PAD.left - PAD.right);
  const y = (v: number) => PAD.top + (1 - (v - lo) / (hi - lo)) * (CHART_H - PAD.top - PAD.bottom);
  const r = (n: number) => Math.round(n * 10) / 10;
  const line = points.map((p, i) => `${i === 0 ? 'M' : 'L'}${r(x(p.t))},${r(y(p.avg))}`).join(' ');
  const upper = points.map((p, i) => `${i === 0 ? 'M' : 'L'}${r(x(p.t))},${r(y(p.max))}`).join(' ');
  const lower = [...points]
    .reverse()
    .map((p) => `L${r(x(p.t))},${r(y(p.min))}`)
    .join(' ');
  const yTicks = [hi, (hi + lo) / 2, lo].map((v) => ({ y: r(y(v)), label: v.toFixed(1) }));
  return {
    line,
    band: `${upper} ${lower} Z`,
    dots: points.map((p) => ({ x: r(x(p.t)), y: r(y(p.avg)), point: p })),
    yTicks,
    min: Math.min(...points.map((p) => p.min)),
    max: Math.max(...points.map((p) => p.max)),
  };
}

export interface DayBar {
  day: string;
  incidents: number;
  anomalies: number;
}

/** Fusionne les comptes par jour des incidents et des anomalies (jours triés, absents = 0). */
export function dayBars(
  incidents: { day: string; count: number }[] | null | undefined,
  anomalies: { day: string; count: number }[] | null | undefined,
): DayBar[] {
  const map = new Map<string, DayBar>();
  for (const d of incidents ?? []) map.set(d.day, { day: d.day, incidents: d.count, anomalies: 0 });
  for (const d of anomalies ?? []) {
    const cur = map.get(d.day) ?? { day: d.day, incidents: 0, anomalies: 0 };
    cur.anomalies = d.count;
    map.set(d.day, cur);
  }
  return [...map.values()].sort((a, b) => a.day.localeCompare(b.day));
}
