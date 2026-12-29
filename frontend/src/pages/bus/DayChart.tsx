import { useEffect, useRef, useState } from 'preact/hooks';
import { AxisTitles } from '../../shared/axis';
import { delayVar } from '../../shared/delay';
import { hm } from '../../shared/format';
import { t } from '../../shared/i18n';
import type { DayStop, DayTrip } from '../../shared/types';
import { arrivalText } from '../../shared/forecast';
import { num, signed } from '../live/DelayChart';

const ML = 56, MR = 16, MT = 22, MB = 38;
/** the chart's height: most of the window, so a day's chart fills the screen, but never squashed */
const heightNow = () => Math.max(320, Math.round(window.innerHeight * 0.62));
/** a drag shorter than this many pixels is a click, not a selection */
const MIN_DRAG = 8;
let clipId = 0;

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

/** the time span of the day's stops, to the minute: what the chart shows until a range is chosen */
export const dayExtent = (trips: DayTrip[]): [number, number] => {
  const ts = trips.flatMap(tr => tr.stops.map(s => s.t));
  const a = Math.floor(Math.min(...ts)), b = Math.ceil(Math.max(...ts));
  return [a, Math.max(a + 1, b)];
};

/** What fits over a trip's strip: "line → direction", the direction cut short when need be, else the line, else nothing. */
const stripLabel = (line: string, direction: string, chars: number) => {
  const full = `${line} → ${direction}`;
  if (full.length <= chars) return full;
  // at least three letters of the direction, or it says nothing
  if (chars >= line.length + 7) return full.slice(0, chars - 1).trimEnd() + '…';
  return line.length <= chars ? line : '';
};

/**
 * One vehicle's delay over its day: time of day across, delay up. Each trip sits on its own shaded strip with its
 * line and direction on top, so the trip boundaries (and the layovers between them) show; the band is the forecast
 * range made about 15 min before the bus came, as on the trip chart, and a dot outside it is a miss. Hovering shows
 * the stop. Dragging across the chart narrows it to that time (`range`, minutes since the day's midnight; null: the
 * whole day), a double click shows the whole day again; the delay axis fits what is in view. The chart takes the
 * width of its box and most of the window's height. Drawn by hand like the trip chart.
 */
export function DayChart({ trips, range, onRange, active, onActive }: {
  trips: DayTrip[]; range: [number, number] | null; onRange: (r: [number, number] | null) => void;
  active: number | null; onActive: (trip: number | null) => void;
}) {
  const box = useRef<HTMLDivElement>(null);
  const [W, setW] = useState(0);
  const [H, setH] = useState(heightNow);
  const [hover, setHover] = useState<Pt | null>(null);
  /** a drag in progress: where it began and where it is now, as minutes */
  const [drag, setDrag] = useState<[number, number] | null>(null);
  const [id] = useState(() => 'day-clip-' + ++clipId);
  useEffect(() => {
    const el = box.current!;
    const ro = new ResizeObserver(([e]) => { setW(Math.floor(e.contentRect.width)); setH(heightNow()); });
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  const all: Pt[] = trips.flatMap((tr, i) => tr.stops.map(s => ({ trip: i, s })));
  if (!all.length) return <div class="day-chart" ref={box} />;

  const [full0, full1] = dayExtent(trips);
  const [t0, t1] = range ?? [full0, full1];
  // the delay axis fits the stops in view, with a minute of margin either side so a cut line is still drawn
  const pts = all.filter(p => p.s.t >= t0 - 1 && p.s.t <= t1 + 1);
  const values = [0, ...pts.flatMap(p => [p.s.delay_min, p.s.lo, p.s.hi]).filter((v): v is number => v != null)];
  const step = niceStep(Math.max(...values) - Math.min(...values) + 1);
  const min = Math.min(0, Math.floor((Math.min(...values) - 0.5) / step) * step);
  const max = Math.max(step, Math.ceil((Math.max(...values) + 0.5) / step) * step);
  const pw = Math.max(W - ML - MR, 1);
  const x = (m: number) => ML + ((m - t0) / (t1 - t0)) * pw;
  const minuteAt = (px: number) => t0 + (Math.max(0, Math.min(pw, px - ML)) / pw) * (t1 - t0);
  const y = (v: number) => MT + ((max - v) / (max - min)) * (H - MT - MB);
  const yTicks: number[] = [];
  for (let v = min; v <= max + 1e-9; v += step) yTicks.push(v);
  // the labels' step in minutes: the smallest that leaves 54 px between them
  const stepMin = [1, 2, 5, 10, 15, 30, 60, 120, 180, 240, 360, 720].find(m => (pw / (t1 - t0)) * m >= 54) ?? 720;
  const xTicks: number[] = [];
  for (let m = Math.ceil(t0 / stepMin) * stepMin; m <= t1; m += stepMin) xTicks.push(m);

  const path = (stops: DayStop[], v: (s: DayStop) => number) =>
    stops.map((s, k) => `${k ? 'L' : 'M'}${x(s.t).toFixed(1)},${y(v(s)).toFixed(1)}`).join('');
  const band = (run: DayStop[]) => run.length > 1
    ? <path d={path(run, s => s.hi!) + run.slice().reverse().map(s => `L${x(s.t).toFixed(1)},${y(s.lo!).toFixed(1)}`).join('') + 'Z'} />
    : <rect x={x(run[0].t) - 2} y={y(run[0].hi!)} width={4} height={Math.max(y(run[0].lo!) - y(run[0].hi!), 1)} />;

  const local = (ev: PointerEvent) => minuteAt(ev.clientX - (ev.currentTarget as SVGRectElement).ownerSVGElement!.getBoundingClientRect().left);
  const down = (ev: PointerEvent) => {
    (ev.currentTarget as SVGRectElement).setPointerCapture(ev.pointerId);
    const m = local(ev);
    setDrag([m, m]);
  };
  const move = (ev: PointerEvent) => {
    const m = local(ev);
    if (drag) { setDrag([drag[0], m]); return; }
    const near = pts.length ? pts.reduce((a, b) => (Math.abs(b.s.t - m) < Math.abs(a.s.t - m) ? b : a)) : null;
    setHover(near);
    onActive(near ? near.trip : null);
  };
  const up = () => {
    if (drag && Math.abs(x(drag[1]) - x(drag[0])) >= MIN_DRAG) {
      const a = Math.min(...drag), b = Math.max(...drag);
      onRange([Math.floor(a), Math.max(Math.floor(a) + 1, Math.ceil(b))]);
      setHover(null);
    }
    setDrag(null);
  };

  return (
    <div class="day-chart" ref={box}>
      {W > 0 && (
        <svg width={W} height={H} role="img" aria-label={t.bus.chartLabel}>
          <defs><clipPath id={id}><rect x={ML} y={0} width={pw} height={H - MB} /></clipPath></defs>
          {trips.map((tr, i) => {
            const first = tr.stops[0].t, last = tr.stops[tr.stops.length - 1].t;
            if (last < t0 || first > t1) return null;
            const a = Math.max(x(first), ML), b = Math.min(x(last), ML + pw);
            const label = stripLabel(tr.line, tr.direction, Math.floor((b - a + 4) / 5.6));   // 5.6 px a letter
            return (
              <g key={tr.trip_id + i} class={'trip' + (i % 2 ? ' odd' : '') + (active === i ? ' on' : '')}>
                <rect x={a - 2} y={MT} width={Math.max(b - a, 0) + 4} height={H - MT - MB} clip-path={`url(#${id})`} />
                {first >= t0 && <line x1={a - 2} x2={a - 2} y1={MT - 16} y2={H - MB} />}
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
            <text key={'h' + m} class="xlab" x={x(m)} y={H - 22} text-anchor="middle">{hm(m % 1440)}</text>
          ))}
          <AxisTitles x={t.axes.time} y={t.axes.delay} height={H} plot={{ left: ML, right: W - MR, top: MT, bottom: H - MB }} />
          <g clip-path={`url(#${id})`}>
            <g class="band">{trips.flatMap((tr, i) => rangeRuns(tr.stops).map((run, k) => <g key={i + '-' + k}>{band(run)}</g>))}</g>
            {trips.map((tr, i) => <path key={'a' + i} class="act" d={path(tr.stops, s => s.delay_min)} />)}
            {pts.map((p, i) => (
              <circle key={i} class={p.s.hit === false ? 'miss' : ''} cx={x(p.s.t)} cy={y(p.s.delay_min)}
                      r={p.s.hit === false ? 3.5 : 2.6} style={{ fill: delayVar(p.s.delay_min) }} />
            ))}
          </g>
          {hover && !drag && <line class="cross" x1={x(hover.s.t)} x2={x(hover.s.t)} y1={MT} y2={H - MB} />}
          {drag && <rect class="brush" x={Math.min(x(drag[0]), x(drag[1]))} y={MT} width={Math.abs(x(drag[1]) - x(drag[0]))} height={H - MT - MB} />}
          <rect class="plot" x={ML - 6} y={MT} width={pw + 12} height={H - MT - MB} fill="transparent"
                onPointerDown={down} onPointerMove={move} onPointerUp={up} onPointerCancel={() => setDrag(null)}
                onDblClick={() => onRange(null)}
                onPointerLeave={() => { if (!drag) { setHover(null); onActive(null); } }} />
        </svg>
      )}
      {hover && !drag && <Tip trip={trips[hover.trip]} s={hover.s} left={x(hover.s.t)} width={W} />}
      <div class="delay-chart-legend muted">
        <span><i class="sw act" />{t.bus.legendDelay}</span>
        <span><i class="sw band" />{t.bus.legendRange}</span>
        <span><i class="sw trip" />{t.bus.legendTrip}</span>
        <span><i class="sw zero" />{t.live.chart.timetable}</span>
        <span>{t.bus.zoomHint}</span>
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
      {s.at && (
        <div>{t.live.chart.forecastBefore} <b>{arrivalText({ at: s.at, p10: s.p10, p90: s.p90 })}</b>
          {s.hit != null && <span class={s.hit ? 'muted' : 'bad'}> {s.hit ? '✓' : '✗'}</span>}</div>
      )}
    </div>
  );
}
