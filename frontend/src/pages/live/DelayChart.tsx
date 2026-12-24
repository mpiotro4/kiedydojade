import { useEffect, useRef, useState } from 'preact/hooks';
import { AxisTitles } from '../../shared/axis';
import { delayVar } from '../../shared/delay';
import { t } from '../../shared/i18n';
import './DelayChart.css';

/** One stop of the trip on the chart. Every number is minutes after the timetable. */
export interface ChartPoint {
  seq: number;
  name: string;
  scheduled: string;
  /** when the bus passed (HH:MM); null for a stop ahead */
  actual: string | null;
  /** the measured delay; null where the bus has not passed */
  delay: number | null;
  /** the forecast range: for a passed stop the one made about 15 min before the bus came, for one ahead the current one */
  lo: number | null;
  hi: number | null;
  /** the forecast time itself, as a delay */
  mid: number | null;
  /** whether the bus came within the range (passed stops with a range only) */
  hit: boolean | null;
}

const H = 204, ML = 56, MR = 16, MT = 10, MB = 36;

/** 5, 2.5, −1 (a real minus sign) */
export const num = (n: number) => (n < 0 ? '−' : '') + (Number.isInteger(n) ? Math.abs(n) : Math.abs(n).toFixed(1));
export const signed = (n: number) => (n > 0 ? '+' : '') + num(n);
/** a range of delays as its middle ± half its width: 3 to 7 min late is 5 ± 2 min */
export const plusMinus = (lo: number, hi: number) => `${num((lo + hi) / 2)} ± ${num((hi - lo) / 2)} min`;

const niceStep = (span: number) => [1, 2, 5, 10, 15, 20, 30].find(s => span / s <= 5) ?? 60;

/** runs of consecutive indexes whose point has something, so a gap breaks the line instead of bridging it */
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
 * The delay along one trip, stop by stop. Solid line: the delay measured at each stop passed (the table's delay
 * column). Band: the forecast range; for a passed stop the one made about 15 min before the bus came, so a dot outside
 * it is a miss; for a stop ahead the current one, with its middle dashed. The zero line is the timetable.
 * Hovering shows the stop with its times. Drawn by hand: a trip has a few dozen stops.
 */
export function DelayChart({ points }: { points: ChartPoint[] }) {
  const box = useRef<HTMLDivElement>(null);
  const [W, setW] = useState(0);
  const [hover, setHover] = useState<number | null>(null);
  useEffect(() => {
    const el = box.current!;
    const ro = new ResizeObserver(([e]) => setW(Math.floor(e.contentRect.width)));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  const n = points.length;
  const values = [0, ...points.flatMap(p => [p.delay, p.lo, p.hi, p.mid]).filter((v): v is number => v != null)];
  const hasData = values.length > 1;
  const step = niceStep(Math.max(...values) - Math.min(...values) + 1);
  const min = Math.min(0, Math.floor((Math.min(...values) - 0.5) / step) * step);
  const max = Math.max(step, Math.ceil((Math.max(...values) + 0.5) / step) * step);
  const pw = Math.max(W - ML - MR, 1);
  const x = (i: number) => ML + (n > 1 ? (i * pw) / (n - 1) : pw / 2);
  const y = (v: number) => MT + ((max - v) / (max - min)) * (H - MT - MB);
  const ticks: number[] = [];
  for (let v = min; v <= max + 1e-9; v += step) ticks.push(v);

  const line = (idx: number[], v: (p: ChartPoint) => number) =>
    idx.map((i, k) => `${k ? 'L' : 'M'}${x(i).toFixed(1)},${y(v(points[i])).toFixed(1)}`).join('');
  const passed = (p: ChartPoint) => p.delay != null;
  const band = (idx: number[]) =>
    line(idx, p => p.hi!) + idx.slice().reverse().map(i => `L${x(i).toFixed(1)},${y(points[i].lo!).toFixed(1)}`).join('') + 'Z';
  // a band of a single stop is a short vertical bar, so it still shows
  const bandOf = (idx: number[]) => (idx.length > 1 ? <path key={idx[0]} d={band(idx)} /> :
    <rect key={idx[0]} x={x(idx[0]) - 3} y={y(points[idx[0]].hi!)} width={6} height={Math.max(y(points[idx[0]].lo!) - y(points[idx[0]].hi!), 1)} />);
  const hasRange = (p: ChartPoint) => p.lo != null && p.hi != null;
  const pastBands = runs(points, p => passed(p) && hasRange(p));
  const aheadBands = runs(points, p => !passed(p) && hasRange(p));
  const measured = runs(points, passed);
  // the dashed forecast starts at the last measured stop, so the two lines meet
  const ahead = runs(points, p => !passed(p) && p.mid != null).map(idx =>
    idx[0] > 0 && passed(points[idx[0] - 1]) ? [idx[0] - 1, ...idx] : idx);
  const last = points.reduce((m, p, i) => (passed(p) ? i : m), -1);
  const labelEvery = Math.max(1, Math.ceil(n / Math.max(pw / 34, 1)));

  const move = (ev: PointerEvent) => {
    const r = (ev.currentTarget as SVGRectElement).ownerSVGElement!.getBoundingClientRect();
    const i = Math.round(((ev.clientX - r.left - ML) / pw) * (n - 1));
    setHover(Math.max(0, Math.min(n - 1, i)));
  };

  const hp = hover != null ? points[hover] : null;
  return (
    <div class="delay-chart" ref={box}>
      {W > 0 && n > 1 && hasData && (
        <svg width={W} height={H} role="img" aria-label={t.live.chart.label}>
          {ticks.map(v => (
            <g key={v} class={v === 0 ? 'zero' : 'grid'}>
              <line x1={ML} x2={W - MR} y1={y(v)} y2={y(v)} />
              <text x={ML - 5} y={y(v) + 3.5} text-anchor="end">{v > 0 ? `+${v}` : num(v)}</text>
            </g>
          ))}
          {last >= 0 && last < n - 1 && <line class="now" x1={x(last)} x2={x(last)} y1={MT} y2={H - MB} />}
          <g class="band past">{pastBands.map(bandOf)}</g>
          <g class="band ahead">{aheadBands.map(bandOf)}</g>
          {ahead.map((idx, k) => <path key={k} class="fc" d={line(idx, p => (passed(p) ? p.delay! : p.mid!))} />)}
          {measured.map((idx, k) => <path key={k} class="act" d={line(idx, p => p.delay!)} />)}
          {points.map((p, i) => passed(p) && (
            <circle key={i} class={p.hit === false ? 'miss' : ''} cx={x(i)} cy={y(p.delay!)} r={p.hit === false ? 4.5 : 3.5}
                    style={{ fill: delayVar(p.delay) }} />
          ))}
          {points.map((p, i) => (i % labelEvery === 0 || i === n - 1) && (i === n - 1 || n - 1 - i >= labelEvery / 2) && (
            <text key={'x' + i} class="xlab" x={x(i)} y={H - 21} text-anchor="middle">{p.seq}</text>
          ))}
          <AxisTitles x={t.axes.stop} y={t.axes.delay} height={H} plot={{ left: ML, right: W - MR, top: MT, bottom: H - MB }} />
          {hover != null && <line class="cross" x1={x(hover)} x2={x(hover)} y1={MT} y2={H - MB} />}
          <rect x={ML - 6} y={MT} width={pw + 12} height={H - MT - MB} fill="transparent"
                onPointerMove={move} onPointerLeave={() => setHover(null)} />
        </svg>
      )}
      {hp && <Tip p={hp} left={x(hover!)} width={W} />}
      {n > 1 && hasData && (
        <div class="delay-chart-legend muted">
          <span><i class="sw act" />{t.live.chart.actual}</span>
          <span><i class="sw band" />{t.live.chart.range}</span>
          <span><i class="sw fc" />{t.live.chart.forecast}</span>
          <span><i class="sw zero" />{t.live.chart.timetable}</span>
        </div>
      )}
    </div>
  );
}

/** the hovered stop in words, beside the crosshair */
function Tip({ p, left, width }: { p: ChartPoint; left: number; width: number }) {
  const range = p.lo != null && p.hi != null ? plusMinus(p.lo, p.hi) : p.mid != null ? `${num(p.mid)} min` : null;
  const flip = left > width / 2;
  return (
    <div class="delay-chart-tip" style={flip ? { right: width - left + 10 } : { left: left + 10 }}>
      <div class="strong">{p.seq}. {p.name}</div>
      <div>{t.live.chart.scheduled} {p.scheduled}{p.actual && <> · {t.live.chart.came} {p.actual}</>}</div>
      {p.delay != null && <div>{t.live.chart.delay} <b>{signed(p.delay)} min</b></div>}
      {range && (
        <div>{p.delay != null ? t.live.chart.forecastBefore : t.live.chart.forecastNow} <b>{range}</b>
          {p.hit != null && <span class={p.hit ? 'muted' : 'bad'}> {p.hit ? '✓' : '✗'}</span>}</div>
      )}
    </div>
  );
}
