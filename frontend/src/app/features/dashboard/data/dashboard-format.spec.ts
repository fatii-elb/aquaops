import {
  bars,
  dayBars,
  donut,
  dualChart,
  formatCount,
  formatDuration,
  initials,
  lineChart,
  mean,
  networkLayout,
  sparkline,
  sum,
  CHART_H,
  DONUT_C,
  MAP_W,
} from './dashboard-format';
import { periodBounds } from './dashboard-api';

describe('dashboard-format', () => {
  it('formate les durées', () => {
    expect(formatDuration(null)).toBe('—');
    expect(formatDuration(45)).toBe('45 s');
    expect(formatDuration(720)).toBe('12 min');
    expect(formatDuration(3600)).toBe('1 h');
    expect(formatDuration(3900)).toBe('1 h 05');
    expect(formatDuration(2 * 86_400 + 3 * 3600)).toBe('2 j 3 h');
  });

  it('distingue zéro et valeur absente', () => {
    expect(formatCount(0)).toBe('0');
    expect(formatCount(null)).toBe('—');
  });

  it('construit les barres dans l’ordre demandé, proportionnelles à la plus grande', () => {
    const b = bars({ LOW: 1, CRITICAL: 4, HIGH: 2 }, { CRITICAL: 'Critique' }, [
      'CRITICAL',
      'HIGH',
      'MEDIUM',
      'LOW',
    ]);
    expect(b.map((x) => x.key)).toEqual(['CRITICAL', 'HIGH', 'LOW']);
    expect(b.map((x) => x.percent)).toEqual([100, 50, 25]);
    expect(b[0].label).toBe('Critique');
    expect(bars(null, {})).toEqual([]);
    expect(bars({ A: 0 }, {})[0].percent).toBe(0);
    expect(bars({ A: 1, B: 3 }, {}).map((x) => x.key)).toEqual(['B', 'A']);
  });

  it('fusionne les comptes par jour', () => {
    expect(
      dayBars(
        [
          { day: '2026-12-02', count: 1 },
          { day: '2026-12-01', count: 2 },
        ],
        [
          { day: '2026-12-02', count: 3 },
          { day: '2026-12-03', count: 1 },
        ],
      ),
    ).toEqual([
      { day: '2026-12-01', incidents: 2, anomalies: 0 },
      { day: '2026-12-02', incidents: 1, anomalies: 3 },
      { day: '2026-12-03', incidents: 0, anomalies: 1 },
    ]);
  });

  it('place les points sur le temps réel et sur un seul axe', () => {
    const c = lineChart(
      [
        { t: '2026-12-05T10:00:00Z', avg: 2, min: 1, max: 3, count: 3 },
        { t: '2026-12-05T11:00:00Z', avg: 3, min: 3, max: 3, count: 1 },
      ],
      '2026-12-05T10:00:00Z',
      '2026-12-05T12:00:00Z',
    );
    expect(c.dots.length).toBe(2);
    expect(c.dots[0].x).toBe(40); // début de période = bord gauche
    expect(c.dots[1].x).toBeCloseTo(40 + (600 - 52) / 2, 0); // milieu de la période
    expect(c.min).toBe(1);
    expect(c.max).toBe(3);
    expect(c.dots[1].y).toBeLessThan(c.dots[0].y); // valeur plus haute = plus haut à l'écran
    expect(c.dots.every((d) => d.y >= 0 && d.y <= CHART_H)).toBe(true);
    expect(c.line.startsWith('M40,')).toBe(true);
    expect(lineChart([], 'a', 'b').line).toBe('');
  });

  it('calcule les bornes de période', () => {
    const now = new Date('2026-12-05T12:00:00Z');
    expect(periodBounds({ zoneId: null, type: null, severity: null, period: '24h' }, now)).toEqual({
      from: '2026-12-04T12:00:00.000Z',
      to: '2026-12-05T12:00:00.000Z',
    });
    expect(periodBounds({ zoneId: null, type: null, severity: null, period: '1h' }, now).from).toBe(
      '2026-12-05T11:00:00.000Z',
    );
  });

  const pt = (t: string, avg: number) => ({ t, avg, min: avg, max: avg, count: 1 });

  it('trace une mini-courbe seulement avec au moins deux points', () => {
    expect(sparkline(null)).toBeNull();
    expect(sparkline([pt('2026-12-05T10:00:00Z', 1)])).toBeNull();
    const s = sparkline([pt('2026-12-05T10:00:00Z', 1), pt('2026-12-05T11:00:00Z', 3)], 80, 28)!;
    expect(s.line).toBe('M0,25 L80,3');
    expect(s.area).toBe('M0,25 L80,3 L80,28 L0,28 Z');
  });

  it('superpose débit et pression, chacun à son échelle', () => {
    const c = dualChart(
      [pt('2026-12-05T10:00:00Z', 10), pt('2026-12-05T12:00:00Z', 30)],
      [pt('2026-12-05T10:00:00Z', 3), pt('2026-12-05T12:00:00Z', 3)],
      '2026-12-05T10:00:00Z',
      '2026-12-05T12:00:00Z',
    );
    expect(c.flowLine).toBe('M0,120 L340,20');
    expect(c.flowArea.endsWith('Z')).toBe(true);
    expect(c.flowMax).toBe(30);
    expect(c.pressureMin).toBe(3);
    expect(c.last).toEqual({ x: 340, y: 20 });
    const empty = dualChart([], null, '2026-12-05T10:00:00Z', '2026-12-05T12:00:00Z');
    expect(empty.flowLine).toBe('');
    expect(empty.flowMax).toBeNull();
  });

  it('découpe le donut des anomalies en parts proportionnelles', () => {
    const d = donut(
      { PUMP_FAULT: 1, LEAK_SUSPECTED: 3, LOW_LEVEL: 0 },
      { LEAK_SUSPECTED: 'Fuite' },
    );
    expect(d.total).toBe(4);
    expect(d.slices.map((s) => s.key)).toEqual(['LEAK_SUSPECTED', 'PUMP_FAULT']);
    expect(d.slices[0].percent).toBe(75);
    expect(d.slices[0].label).toBe('Fuite');
    expect(d.slices[0].offset === 0).toBe(true);
    expect(d.slices[1].offset).toBeCloseTo(-DONUT_C * 0.75, 0);
    expect(donut(null, {}).slices).toEqual([]);
  });

  it('place les zones autour du nœud central', () => {
    const one = networkLayout(['A']);
    expect(one.nodes[0].x).toBeLessThan(one.hub.x);
    const four = networkLayout(['A', 'B', 'C', 'D']);
    expect(four.nodes).toHaveLength(4);
    for (const n of four.nodes) {
      expect(n.x).toBeGreaterThanOrEqual(0);
      expect(n.x).toBeLessThanOrEqual(MAP_W);
      expect(n.left).toBeGreaterThan(0);
    }
  });

  it('calcule moyenne, somme et initiales en ignorant les valeurs absentes', () => {
    expect(mean([2, null, 4])).toBe(3);
    expect(mean([null])).toBeNull();
    expect(sum([1, undefined, 2])).toBe(3);
    expect(sum([])).toBeNull();
    expect(initials('y.mansouri')).toBe('YM');
    expect(initials('admin1')).toBe('AD');
    expect(initials(null)).toBe('?');
  });
});
