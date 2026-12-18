import { useEffect, useRef, useState } from 'preact/hooks';
import { delayVar } from '../../shared/delay';
import { t } from '../../shared/i18n';
import type { BrigadeRun } from '../../shared/types';
import { num, plusMinus, signed } from '../live/DelayChart';
import '../live/DelayChart.css';

const H = 210, ML = 40, MR = 12, MT = 12, MB = 26;
const niceStep = (span: number) => [1, 2, 5, 10, 15, 20, 30].find(s => span / s <= 5) ?? 60;

/** the value a run is drawn at: measured when it reached B, else the forecast */
const level = (r: BrigadeRun) => r.status === 'done' ? r.delay_min : r.forecast_min;

/** runs of consecutive indexes that have a value, so a gap breaks the line */
function runsOf(runs: BrigadeRun[], has: (r: BrigadeRun) => boolean): number[][] {
  const out: number[][] = [];
  let cur: number[] = [];
  runs.forEach((r, i) => {
    if (has(r)) cur.push(i);
    else if (cur.length) { out.push(cur); cur = []; }
  });
  if (cur.length) out.push(cur);
  return out;
}

/**
 * The delay at the destination over one brigade's runs of the day, in timetable order (the arrival times in 24 h
 * across, delay up). Solid line and dots: measured when the run reached B. Dashed line and band: the forecast with
 * its 8-in-10 range for the runs still to come. Ring: the delay of a bus on the way as of now. Grey whisker: what the
 * same run did on earlier days (median and spread). The chosen run is shaded. Hovering or touching shows a run.
 * Drawn by hand in the style of the trip chart, so it needs no chart library.
 */
export function BrigadeChart({ runs, chosen }: { runs: BrigadeRun[]; chosen: string | null }) {
  const box = useRef<HTMLDivElement>(null);
  const [W, setW] = useState(0);
  const [hover, setHover] = useState<number | null>(null);
  useEffect(() => {
    const ro = new ResizeObserver(([e]) => setW(Math.floor(e.contentRect.width)));
    ro.observe(box.current!);
    return () => ro.disconnect();
  }, []);

  const n = runs.length;
  const values = [0, ...runs.flatMap(r => [level(r), r.lo, r.hi, r.current_delay_min, r.typical?.min, r.typical?.max])
    .filter((v): v is number => v != null)];
  const step = niceStep(Math.max(...values) - Math.min(...values) + 1);
  const min = Math.min(0, Math.floor((Math.min(...values) - 0.5) / step) * step);
  const max = Math.max(step, Math.ceil((Math.max(...values) + 0.5) / step) * step);
  const pw = Math.max(W - ML - MR, 1);
  const slot = pw / Math.max(n, 1);
  const x = (i: number) => ML + slot * (i + 0.5);
  const y = (v: number) => MT + ((max - v) / (max - min)) * (H - MT - MB);
  const ticks: number[] = [];
  for (let v = min; v <= max + 1e-9; v += step) ticks.push(v);
  const labelEvery = Math.max(1, Math.ceil(n / Math.max(Math.floor(pw / 44), 1)));

  const line = (idx: number[], v: (r: BrigadeRun) => number) =>
    idx.map((i, k) => `${k ? 'L' : 'M'}${x(i).toFixed(1)},${y(v(runs[i])).toFixed(1)}`).join('');
  const measured = runsOf(runs, r => r.status === 'done' && r.delay_min != null);
  // the dashed forecast starts at the last measured run, so the two lines meet
  const ahead = runsOf(runs, r => r.status !== 'done' && r.forecast_min != null).map(idx =>
    idx[0] > 0 && runs[idx[0] - 1].status === 'done' && runs[idx[0] - 1].delay_min != null ? [idx[0] - 1, ...idx] : idx);
  const bands = runsOf(runs, r => r.status !== 'done' && r.lo != null && r.hi != null);
  const bandOf = (idx: number[]) => idx.length > 1
    ? <path key={idx[0]} d={line(idx, r => r.hi!) + idx.slice().reverse().map(i => `L${x(i).toFixed(1)},${y(runs[i].lo!).toFixed(1)}`).join('') + 'Z'} />
    : <rect key={idx[0]} x={x(idx[0]) - 4} y={y(runs[idx[0]].hi!)} width={8} height={Math.max(y(runs[idx[0]].lo!) - y(runs[idx[0]].hi!), 1)} />;
  const nTypical = Math.max(0, ...runs.map(r => r.typical?.n ?? 0));
  const hasData = runs.some(r => level(r) != null || r.current_delay_min != null || r.typical);

  const move = (ev: PointerEvent) => {
    const r = (ev.currentTarget as SVGRectElement).ownerSVGElement!.getBoundingClientRect();
    setHover(Math.max(0, Math.min(n - 1, Math.floor((ev.clientX - r.left - ML) / slot))));
  };
  const hr = hover != null ? runs[hover] : null;

  return (
    <div class="delay-chart brigade-chart" ref={box}>
      {W > 0 && n > 0 && hasData && (
        <svg width={W} height={H} role="img" aria-label={t.planner.brigade.label}>
          {ticks.map(v => (
            <g key={v} class={v === 0 ? 'zero' : 'grid'}>
              <line x1={ML} x2={W - MR} y1={y(v)} y2={y(v)} />
              <text x={ML - 5} y={y(v) + 3.5} text-anchor="end">{v > 0 ? `+${v}` : num(v)}</text>
            </g>
          ))}
          {runs.map((r, i) => r.trip_id === chosen && (
            <rect key={'c' + i} class="chosen" x={x(i) - slot / 2} y={MT} width={slot} height={H - MT - MB} />
          ))}
          <g class="band ahead">{bands.map(bandOf)}</g>
          {runs.map((r, i) => r.typical && (
            <g key={'t' + i} class="typical">
              <line x1={x(i)} x2={x(i)} y1={y(r.typical.min)} y2={y(r.typical.max)} />
              <line x1={x(i) - 4} x2={x(i) + 4} y1={y(r.typical.median)} y2={y(r.typical.median)} class="med" />
            </g>
          ))}
          {ahead.map((idx, k) => <path key={k} class="fc" d={line(idx, r => level(r)!)} />)}
          {measured.map((idx, k) => <path key={k} class="act" d={line(idx, r => r.delay_min!)} />)}
          {runs.map((r, i) => level(r) != null && (
            <circle key={i} cx={x(i)} cy={y(level(r)!)} r={r.trip_id === chosen ? 5 : 3.5}
                    class={r.status === 'done' ? '' : 'pred'} style={{ fill: delayVar(level(r)) }} />
          ))}
          {runs.map((r, i) => r.status === 'running' && r.current_delay_min != null && (
            <circle key={'n' + i} class="ring" cx={x(i)} cy={y(r.current_delay_min)} r={5.5} />
          ))}
          {runs.map((r, i) => (i % labelEvery === 0 || i === n - 1) && (i === n - 1 || n - 1 - i >= labelEvery / 2) && (
            <text key={'x' + i} class="xlab" x={x(i)} y={H - 8} text-anchor="middle">{r.arrival_scheduled}</text>
          ))}
          {hover != null && <line class="cross" x1={x(hover)} x2={x(hover)} y1={MT} y2={H - MB} />}
          <rect x={ML} y={MT} width={pw} height={H - MT - MB} fill="transparent" style={{ touchAction: 'pan-y' }}
                onPointerMove={move} onPointerDown={move} onPointerLeave={() => setHover(null)} />
        </svg>
      )}
      {hr && <Tip r={hr} left={x(hover!)} width={W} />}
      {n > 0 && hasData && (
        <div class="delay-chart-legend muted">
          <span><i class="sw act" />{t.planner.brigade.measured}</span>
          <span><i class="sw fc" />{t.planner.brigade.forecast}</span>
          <span><i class="sw band" />{t.planner.brigade.range}</span>
          <span><i class="sw ring" />{t.planner.brigade.current}</span>
          {nTypical > 0 && <span><i class="sw typ" />{t.planner.brigade.typical(nTypical)}</span>}
          <span><i class="sw zero" />{t.planner.brigade.timetable}</span>
        </div>
      )}
    </div>
  );
}

const statusText = (s: BrigadeRun['status']) =>
  s === 'done' ? t.planner.brigade.statusDone : s === 'running' ? t.planner.brigade.statusRunning : t.planner.brigade.statusAhead;

/** the hovered run in words, beside the crosshair */
function Tip({ r, left, width }: { r: BrigadeRun; left: number; width: number }) {
  const b = t.planner.brigade;
  const flip = left > width / 2;
  return (
    <div class="delay-chart-tip" style={flip ? { right: width - left + 10 } : { left: left + 10 }}>
      <div class="strong">{b.runTitle(r.departure_scheduled, r.arrival_scheduled)} <span class="muted">· {statusText(r.status)}</span></div>
      {r.status === 'done' && r.delay_min != null && <div>{b.doneAt} <b>{signed(r.delay_min)} min</b></div>}
      {r.status !== 'done' && r.forecast_min != null && (
        <div>{b.forecastAt} <b>{r.lo != null && r.hi != null ? plusMinus(r.lo, r.hi) : `${num(r.forecast_min)} min`}</b></div>
      )}
      {r.status === 'running' && r.current_delay_min != null && <div>{b.currentNow} <b>{signed(r.current_delay_min)} min</b></div>}
      {r.typical && <div>{b.typicalAt(r.typical.n)} <b>{signed(r.typical.median)} min</b> <span class="muted">({num(r.typical.min)} … {num(r.typical.max)})</span></div>}
    </div>
  );
}
