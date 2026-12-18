import { useEffect, useRef, useState } from 'preact/hooks';
import { delayVar } from '../../shared/delay';
import { hm } from '../../shared/format';
import { t } from '../../shared/i18n';
import type { DayStop, DayTrip } from '../../shared/types';
import { num, plusMinus, signed } from '../live/DelayChart';

const H = 280, ML = 44, MR = 16, MT = 22, MB = 24;

const niceStep = (span: number) => [1, 2, 5, 10, 15, 20, 30].find(s => span / s <= 6) ?? 60;

/** a stop of the day with the trip it belongs to */
interface Pt { trip: number; s: DayStop }

/** runs of consecutive stops of one trip that have a forecast range, so the band breaks where there is none */
function rangeRuns(stops: DayStop[]): DayStop[][] {
  const out: DayStop[][] = [];
  let cur: DayStop[] = [];
  for (const s of stops) {
    if (s.lo != null && s.hi != null) cur.push(s);
    else if (cur.length) { out.push(cur); cur = []; }
  }
  if (cur.length) out.push(cur);
  return out;
}

/**
 * One vehicle's delay over its whole day: time of day across, delay up, one line per trip. Each trip sits on its
 * own shaded strip with its line and direction on top, so the trip boundaries (and the layovers between them) show;
 * the band is the forecast range made about 15 min before the bus came, as on the trip chart, and a dot outside it
 * is a miss. Hovering shows the stop. Drawn by hand like the trip chart: a day is a few hundred stops.
 */
export function DayChart({ trips, active, onActive }:
  { trips: DayTrip[]; active: number | null; onActive: (trip: number | null) => void }) {
  const box = useRef<HTMLDivElement>(null);
  const [W, setW] = useState(0);
  const [hover, setHover] = useState<Pt | null>(null);
  useEffect(() => {
    const el = box.current!;
    const ro = new ResizeObserver(([e]) => setW(Math.floor(e.contentRect.width)));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  const pts: Pt[] = trips.flatMap((tr, i) => tr.stops.map(s => ({ trip: i, s })));
  if (!pts.length) return <div class="day-chart" ref={box} />;

  const ts = pts.map(p => p.s.t);
  const t0 = Math.floor(Math.min(...ts) / 60) * 60;
  const t1 = Math.max(t0 + 60, Math.ceil(Math.max(...ts) / 60) * 60);
  const values = [0, ...pts.flatMap(p => [p.s.delay_min, p.s.lo, p.s.hi]).filter((v): v is number => v != null)];
  const step = niceStep(Math.max(...values) - Math.min(...values) + 1);
  const min = Math.min(0, Math.floor((Math.min(...values) - 0.5) / step) * step);
  const max = Math.max(step, Math.ceil((Math.max(...values) + 0.5) / step) * step);
  const pw = Math.max(W - ML - MR, 1);
  const x = (m: number) => ML + ((m - t0) / (t1 - t0)) * pw;
  const y = (v: number) => MT + ((max - v) / (max - min)) * (H - MT - MB);
  const yTicks: number[] = [];
  for (let v = min; v <= max + 1e-9; v += step) yTicks.push(v);
  const hourStep = [1, 2, 3, 4, 6].find(h => (pw / ((t1 - t0) / 60)) * h >= 44) ?? 12;
  const xTicks: number[] = [];
  for (let m = t0; m <= t1; m += 60 * hourStep) xTicks.push(m);

  const path = (stops: DayStop[], v: (s: DayStop) => number) =>
    stops.map((s, k) => `${k ? 'L' : 'M'}${x(s.t).toFixed(1)},${y(v(s)).toFixed(1)}`).join('');
  const band = (run: DayStop[]) => run.length > 1
    ? <path d={path(run, s => s.hi!) + run.slice().reverse().map(s => `L${x(s.t).toFixed(1)},${y(s.lo!).toFixed(1)}`).join('') + 'Z'} />
    : <rect x={x(run[0].t) - 2} y={y(run[0].hi!)} width={4} height={Math.max(y(run[0].lo!) - y(run[0].hi!), 1)} />;

  const move = (ev: PointerEvent) => {
    const r = (ev.currentTarget as SVGRectElement).ownerSVGElement!.getBoundingClientRect();
    const m = t0 + ((ev.clientX - r.left - ML) / pw) * (t1 - t0);
    const near = pts.reduce((a, b) => (Math.abs(b.s.t - m) < Math.abs(a.s.t - m) ? b : a));
    setHover(near);
    onActive(near.trip);
  };

  return (
    <div class="day-chart" ref={box}>
      {W > 0 && (
        <svg width={W} height={H} role="img" aria-label={t.bus.chartLabel}>
          {trips.map((tr, i) => {
            const a = x(tr.stops[0].t), b = x(tr.stops[tr.stops.length - 1].t);
            // the line and direction if they fit over the trip, else the line alone, else nothing
            const full = `${tr.line} → ${tr.direction}`;
            const label = full.length * 5.6 <= b - a + 4 ? full : tr.line.length * 6 <= b - a + 4 ? tr.line : '';
            return (
              <g key={tr.trip_id + i} class={'trip' + (i % 2 ? ' odd' : '') + (active === i ? ' on' : '')}>
                <rect x={a - 2} y={MT} width={Math.max(b - a, 0) + 4} height={H - MT - MB} />
                <line x1={a - 2} x2={a - 2} y1={MT - 16} y2={H - MB} />
                <text x={a} y={MT - 6}>{label}</text>
              </g>
            );
          })}
          {yTicks.map(v => (
            <g key={v} class={v === 0 ? 'zero' : 'grid'}>
              <line x1={ML} x2={W - MR} y1={y(v)} y2={y(v)} />
              <text x={ML - 5} y={y(v) + 3.5} text-anchor="end">{v > 0 ? `+${v}` : num(v)}</text>
            </g>
          ))}
          {xTicks.map(m => (
            <text key={'h' + m} class="xlab" x={x(m)} y={H - 8} text-anchor="middle">{hm(m % 1440)}</text>
          ))}
          <g class="band">{trips.flatMap((tr, i) => rangeRuns(tr.stops).map((run, k) => <g key={i + '-' + k}>{band(run)}</g>))}</g>
          {trips.map((tr, i) => <path key={'a' + i} class="act" d={path(tr.stops, s => s.delay_min)} />)}
          {pts.map((p, i) => (
            <circle key={i} class={p.s.hit === false ? 'miss' : ''} cx={x(p.s.t)} cy={y(p.s.delay_min)}
                    r={p.s.hit === false ? 3.5 : 2.6} style={{ fill: delayVar(p.s.delay_min) }} />
          ))}
          {hover && <line class="cross" x1={x(hover.s.t)} x2={x(hover.s.t)} y1={MT} y2={H - MB} />}
          <rect x={ML - 6} y={MT} width={pw + 12} height={H - MT - MB} fill="transparent"
                onPointerMove={move} onPointerLeave={() => { setHover(null); onActive(null); }} />
        </svg>
      )}
      {hover && <Tip trip={trips[hover.trip]} s={hover.s} left={x(hover.s.t)} width={W} />}
      <div class="delay-chart-legend muted">
        <span><i class="sw act" />{t.bus.legendDelay}</span>
        <span><i class="sw band" />{t.bus.legendRange}</span>
        <span><i class="sw trip" />{t.bus.legendTrip}</span>
        <span><i class="sw zero" />{t.live.chart.timetable}</span>
      </div>
    </div>
  );
}

/** the hovered stop in words, beside the crosshair: the trip, the stop, its times, delay and forecast */
function Tip({ trip, s, left, width }: { trip: DayTrip; s: DayStop; left: number; width: number }) {
  const flip = left > width / 2;
  return (
    <div class="delay-chart-tip" style={flip ? { right: width - left + 10 } : { left: left + 10 }}>
      <div class="strong">{trip.line} → {trip.direction} <span class="muted">· {t.live.brigadeTip(trip.brigade)}</span></div>
      <div>{s.seq}. {s.name}</div>
      <div>{t.live.chart.scheduled} {s.scheduled} · {t.live.chart.came} {s.actual.slice(0, 5)}</div>
      <div>{t.live.chart.delay} <b>{signed(s.delay_min)} min</b></div>
      {(s.lo != null && s.hi != null || s.mid != null) && (
        <div>{t.live.chart.forecastBefore} <b>{s.lo != null && s.hi != null ? plusMinus(s.lo, s.hi) : `${num(s.mid!)} min`}</b>
          {s.hit != null && <span class={s.hit ? 'muted' : 'bad'}> {s.hit ? '✓' : '✗'}</span>}</div>
      )}
    </div>
  );
}
