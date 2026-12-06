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
  WATER_QUALITY: "Qualité de l'eau",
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

/* ===== Mise en forme « maquette » : mini-courbes, double courbe, donut, carte du réseau ===== */

export interface Sparkline {
  line: string;
  area: string;
}

/**
 * Mini-courbe (moyennes d'une série) dans une boîte w x h. Moins de deux points : rien à tracer (null).
 */
export function sparkline(
  points: SeriesPoint[] | null | undefined,
  w = 80,
  h = 28,
): Sparkline | null {
  if (!points || points.length < 2) return null;
  const values = points.map((p) => p.avg);
  let lo = Math.min(...values);
  let hi = Math.max(...values);
  if (hi === lo) {
    hi += 1;
    lo -= 1;
  }
  const r = (n: number) => Math.round(n * 10) / 10;
  const step = w / (points.length - 1);
  const coords = values.map((v, i) => [r(i * step), r(3 + (1 - (v - lo) / (hi - lo)) * (h - 6))]);
  const line = coords.map(([x, y], i) => `${i === 0 ? 'M' : 'L'}${x},${y}`).join(' ');
  return { line, area: `${line} L${w},${h} L0,${h} Z` };
}

export const DUAL_W = 340;
export const DUAL_H = 140;

export interface DualChart {
  flowLine: string;
  flowArea: string;
  pressureLine: string;
  flowMax: number | null;
  pressureMin: number | null;
  pressureMax: number | null;
  /** Dernier point du débit (pastille). */
  last: { x: number; y: number } | null;
}

/**
 * Débit (aire) et pression (pointillés) sur le même cadre, chacun à sa propre échelle verticale.
 * Les abscisses suivent le temps (from..to).
 */
export function dualChart(
  flow: SeriesPoint[] | null | undefined,
  pressure: SeriesPoint[] | null | undefined,
  from: string,
  to: string,
): DualChart {
  const t0 = Date.parse(from);
  const t1 = Math.max(Date.parse(to), t0 + 1);
  const r = (n: number) => Math.round(n * 10) / 10;
  const x = (t: string) => r(((Date.parse(t) - t0) / (t1 - t0)) * DUAL_W);
  const scale = (pts: SeriesPoint[], top: number, bottom: number) => {
    let lo = Math.min(...pts.map((p) => p.avg));
    let hi = Math.max(...pts.map((p) => p.avg));
    if (hi === lo) {
      hi += 1;
      lo -= 1;
    }
    return (v: number) => r(top + (1 - (v - lo) / (hi - lo)) * (bottom - top));
  };
  const path = (pts: SeriesPoint[], y: (v: number) => number) =>
    pts.map((p, i) => `${i === 0 ? 'M' : 'L'}${x(p.t)},${y(p.avg)}`).join(' ');

  let flowLine = '';
  let flowArea = '';
  let last: DualChart['last'] = null;
  if (flow && flow.length > 0) {
    const y = scale(flow, 20, 120);
    flowLine = path(flow, y);
    flowArea = `${flowLine} L${x(flow[flow.length - 1].t)},${DUAL_H} L${x(flow[0].t)},${DUAL_H} Z`;
    const l = flow[flow.length - 1];
    last = { x: x(l.t), y: y(l.avg) };
  }
  let pressureLine = '';
  if (pressure && pressure.length > 0) {
    pressureLine = path(pressure, scale(pressure, 60, 130));
  }
  const avgs = (pts: SeriesPoint[] | null | undefined) => (pts ?? []).map((p) => p.avg);
  const fl = avgs(flow);
  const pr = avgs(pressure);
  return {
    flowLine,
    flowArea,
    pressureLine,
    flowMax: fl.length ? Math.max(...fl) : null,
    pressureMin: pr.length ? Math.min(...pr) : null,
    pressureMax: pr.length ? Math.max(...pr) : null,
    last,
  };
}

export interface DonutSlice {
  key: string;
  label: string;
  value: number;
  percent: number;
  color: string;
  dash: string;
  offset: number;
}

/** Couleurs des types d'anomalie (charte : erreur, ambre, primaire, secondaire). */
export const TYPE_COLORS: Record<string, string> = {
  LEAK_SUSPECTED: '#ba1a1a',
  SENSOR_SILENT: '#f59e0b',
  LOW_LEVEL: '#006194',
  PUMP_FAULT: '#565e74',
  WATER_QUALITY: '#00855b',
};
const EXTRA_COLORS = ['#00855b', '#7c5800', '#4a6a8a', '#8b4a62'];

/** Circonférence du donut (rayon 38 dans un viewBox 100 x 100). */
export const DONUT_C = Math.round(2 * Math.PI * 38 * 10) / 10;

/** Parts d'un donut SVG (stroke-dasharray), triées par valeur décroissante. */
export function donut(
  counts: Record<string, number> | null | undefined,
  labels: Record<string, string>,
): { total: number; slices: DonutSlice[] } {
  const entries = Object.entries(counts ?? {})
    .filter(([, v]) => v > 0)
    .sort((a, b) => b[1] - a[1]);
  const total = entries.reduce((s, [, v]) => s + v, 0);
  let acc = 0;
  let extra = 0;
  const slices = entries.map(([key, value]) => {
    const len = Math.round((value / total) * DONUT_C * 10) / 10;
    const slice: DonutSlice = {
      key,
      label: labels[key] ?? key,
      value,
      percent: Math.round((value / total) * 100),
      color: TYPE_COLORS[key] ?? EXTRA_COLORS[extra++ % EXTRA_COLORS.length],
      dash: `${len} ${DONUT_C}`,
      offset: -Math.round(acc * 10) / 10,
    };
    acc += len;
    return slice;
  });
  return { total, slices };
}

export const MAP_W = 900;
export const MAP_H = 440;

export interface MapNode<Z> {
  zone: Z;
  x: number;
  y: number;
  /** Position en % de la carte (pour les étiquettes HTML posées sur le SVG). */
  left: number;
  top: number;
}

/**
 * Schéma du réseau : un nœud central (le réseau) et une zone par nœud, répartis sur une ellipse (repère MAP_W x MAP_H,
 * étiré à la taille de la carte).
 * Les positions ne dépendent que du nombre de zones (aucune coordonnée géographique n'existe dans les données).
 */
export function networkLayout<Z>(zones: Z[]): {
  hub: { x: number; y: number };
  nodes: MapNode<Z>[];
} {
  // Le schéma occupe les deux tiers gauches : la bulle d'état est posée à droite.
  const hub = { x: 330, y: MAP_H / 2 };
  const rx = 250;
  const ry = 150;
  const n = zones.length;
  const nodes = zones.map((zone, i) => {
    // Une seule zone : à gauche du centre ; sinon, répartition régulière en partant du haut à gauche.
    const angle = n === 1 ? Math.PI : Math.PI + (i * 2 * Math.PI) / n - Math.PI / 4;
    const x = Math.round(hub.x + rx * Math.cos(angle));
    const y = Math.round(hub.y + ry * Math.sin(angle));
    return {
      zone,
      x,
      y,
      left: Math.round((x / MAP_W) * 1000) / 10,
      top: Math.round((y / MAP_H) * 1000) / 10,
    };
  });
  return { hub, nodes };
}

/** Moyenne des valeurs connues (null si aucune). */
export function mean(values: (number | null | undefined)[]): number | null {
  const known = values.filter((v): v is number => v !== null && v !== undefined);
  return known.length ? known.reduce((s, v) => s + v, 0) / known.length : null;
}

/** Somme des valeurs connues (null si aucune). */
export function sum(values: (number | null | undefined)[]): number | null {
  const known = values.filter((v): v is number => v !== null && v !== undefined);
  return known.length ? known.reduce((s, v) => s + v, 0) : null;
}

/** Initiales d'un nom d'utilisateur (« y.mansouri » → « YM »). */
export function initials(name: string | null | undefined): string {
  if (!name) return '?';
  const parts = name.split(/[\s._-]+/).filter(Boolean);
  return (parts.length > 1 ? parts[0][0] + parts[1][0] : name.slice(0, 2)).toUpperCase();
}
