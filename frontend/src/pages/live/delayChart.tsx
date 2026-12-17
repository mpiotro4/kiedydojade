import { delayVar } from '../../shared/delay';

/** One stop of the trip on the chart; every number is minutes after the timetable. */
export interface ChartPoint {
  name: string;
  /** measured delay; null where the bus has not passed */
  actual: number | null;
  /** forecast middle (the forecast time itself) */
  fc: number | null;
  /** the forecast range, null without one */
  lo: number | null;
  hi: number | null;
  /** the tooltip: what the stop says in words */
  tip: string;
}

const W = 600, H = 170, ML = 32, MR = 8, MT = 8, MB = 14;

const niceStep = (span: number) => [1, 2, 5, 10, 20, 30].find(s => span / s <= 6) ?? 60;

/** Runs of consecutive points that have something, as index lists. */
function runs(points: ChartPoint[], has: (p: ChartPoint) => boolean): number[][] {
  const out: number[][] = [];
  let cur: number[] = [];
  points.forEach((p, i) => {
    if (has(p)) cur.push(i);
    else if (cur.length) { out.push(cur); cur = []; }
  });
  if (cur.length) out.push(cur);
  return out;
}

/**
 * The delay along the trip: measured delay of the stops passed (line), the forecast range of each stop (band: for a
 * passed stop what was forecast about 15 min before it, for one ahead the current one) and the current forecast of
 * the stops ahead (dashed). The zero line is the timetable. A drawing, not a library: the trip has a few dozen stops.
 */
export function DelayChart({ points, legend }: { points: ChartPoint[]; legend: { actual: string; range: string; forecast: string; timetable: string } }) {
  const n = points.length;
  if (n < 2) return null;
  const values = [0, ...points.flatMap(p => [p.actual, p.fc, p.lo, p.hi]).filter((v): v is number => v != null)];
  const step = niceStep(Math.max(...values) - Math.min(...values) + 2);
  const min = Math.floor((Math.min(...values) - 0.5) / step) * step;
  const max = Math.ceil((Math.max(...values) + 0.5) / step) * step;
  const x = (i: number) => ML + (i * (W - ML - MR)) / (n - 1);
  const y = (v: number) => MT + ((max - v) / (max - min)) * (H - MT - MB);
  const colW = (W - ML - MR) / (n - 1);

  const ticks: number[] = [];
  for (let v = min; v <= max + 1e-9; v += step) ticks.push(v);
  const path = (idx: number[], v: (p: ChartPoint) => number) => idx.map((i, k) => `${k ? 'L' : 'M'}${x(i).toFixed(1)},${y(v(points[i])).toFixed(1)}`).join('');

  const bands = runs(points, p => p.lo != null && p.hi != null).map(idx =>
    path(idx, p => p.hi!) + idx.slice().reverse().map(i => `L${x(i).toFixed(1)},${y(points[i].lo!).toFixed(1)}`).join('') + 'Z');
  const measured = runs(points, p => p.actual != null);
  // the dashed forecast starts at the last measured point, so the line is continuous
  const ahead = runs(points, p => p.actual == null && p.fc != null).map(idx => {
    const before = idx[0] - 1;
    return before >= 0 && points[before].actual != null ? [before, ...idx] : idx;
  });

  return (
    <div class="delay-chart">
      <svg viewBox={`0 0 ${W} ${H}`} width="100%" role="img" aria-label={legend.actual}>
        {ticks.map(v => (
          <g key={v}>
            <line x1={ML} x2={W - MR} y1={y(v)} y2={y(v)} style={{ stroke: 'var(--line)' }} stroke-width={v === 0 ? 1.5 : 0.5}
                  stroke-dasharray={v === 0 ? undefined : '2 3'} />
            <text x={ML - 4} y={y(v) + 3} text-anchor="end" font-size="9" style={{ fill: 'var(--muted)' }}>{v > 0 ? `+${v}` : v}</text>
          </g>
        ))}
        {bands.map((d, i) => <path key={i} d={d} style={{ fill: 'var(--soft)' }} fill-opacity="0.22" stroke="none" />)}
        {ahead.map((idx, i) => <path key={i} d={path(idx, p => p.actual ?? p.fc!)} fill="none" style={{ stroke: 'var(--muted)' }}
                                     stroke-width="1.5" stroke-dasharray="4 3" />)}
        {measured.map((idx, i) => <path key={i} d={path(idx, p => p.actual!)} fill="none" style={{ stroke: 'var(--fg)' }} stroke-width="1.6" />)}
        {points.map((p, i) => p.actual != null && (
          <circle key={i} cx={x(i)} cy={y(p.actual)} r="2.5" style={{ fill: delayVar(p.actual), stroke: 'var(--bg)' }} stroke-width="0.8" />
        ))}
        {points.map((p, i) => (
          <rect key={i} x={x(i) - colW / 2} y={MT} width={colW} height={H - MT - MB} fill="transparent">
            <title>{p.tip}</title>
          </rect>
        ))}
      </svg>
      <div class="delay-chart-legend muted">
        <span><i class="swatch line" /> {legend.actual}</span>
        <span><i class="swatch band" /> {legend.range}</span>
        <span><i class="swatch dash" /> {legend.forecast}</span>
        <span>{legend.timetable}</span>
      </div>
    </div>
  );
}
