import { useEffect, useRef, useState } from 'preact/hooks';
import { AxisTitles } from '../../shared/axis';
import { delayVar } from '../../shared/delay';
import { t } from '../../shared/i18n';
import type { PlanRide, PlanTypical } from '../../shared/types';
import { arrivalText } from '../../shared/forecast';
import { num, signed } from '../live/DelayChart';
import '../live/DelayChart.css';

const H = 234, ML = 54, MR = 12, MT = 12, MB = 54;
const niceStep = (span: number) => [1, 2, 5, 10, 15, 20, 30].find(s => span / s <= 5) ?? 60;

/** the app's own estimate of the delay at B: the last of the models (the naive one comes first), else the ride's forecast */
function estimate(r: PlanRide): { mid: number; pm: number | null } | null {
  const e = r.estimates[r.estimates.length - 1];
  if (e) return { mid: e.delay_min, pm: e.plus_minus_min };
  return r.arrival_delay_min != null ? { mid: r.arrival_delay_min, pm: null } : null;
}

/**
 * For choosing a bus: the next buses side by side (in order of departure), each with the delay expected at the
 * destination, its 8-in-10 range, the delay of the bus right now if it is on the road, and what the same run did on
 * earlier days (median and spread). Under each bus its departure and expected arrival, in 24 h. The chosen bus is
 * shaded; touching or hovering a bus shows the numbers, and a tap on it chooses it. Drawn by hand like the trip chart.
 */
export function RidesChart({ rides, chosen, typical, onPick }: {
  rides: PlanRide[]; chosen: string | null; typical: Record<string, PlanTypical>; onPick: (tripId: string) => void;
}) {
  const box = useRef<HTMLDivElement>(null);
  const [W, setW] = useState(0);
  const [hover, setHover] = useState<number | null>(null);
  useEffect(() => {
    const ro = new ResizeObserver(([e]) => setW(Math.floor(e.contentRect.width)));
    ro.observe(box.current!);
    return () => ro.disconnect();
  }, []);

  const n = rides.length;
  const est = rides.map(estimate);
  const values = [0, ...rides.flatMap((r, i) => {
    const e = est[i], ty = typical[r.trip_id];
    return [e?.mid, e && e.pm != null ? e.mid - e.pm : null, e && e.pm != null ? e.mid + e.pm : null,
      r.last_seen?.delay_min, ty?.min, ty?.max];
  }).filter((v): v is number => v != null)];
  const step = niceStep(Math.max(...values) - Math.min(...values) + 1);
  const min = Math.min(0, Math.floor((Math.min(...values) - 0.5) / step) * step);
  const max = Math.max(step, Math.ceil((Math.max(...values) + 0.5) / step) * step);
  const pw = Math.max(W - ML - MR, 1);
  const slot = pw / Math.max(n, 1);
  const x = (i: number) => ML + slot * (i + 0.5);
  const y = (v: number) => MT + ((max - v) / (max - min)) * (H - MT - MB);
  const ticks: number[] = [];
  for (let v = min; v <= max + 1e-9; v += step) ticks.push(v);
  const nTypical = Math.max(0, ...rides.map(r => typical[r.trip_id]?.n ?? 0));
  const hasData = est.some(Boolean) || rides.some(r => r.last_seen?.delay_min != null);

  const at = (ev: PointerEvent) => {
    const r = (ev.currentTarget as SVGRectElement).ownerSVGElement!.getBoundingClientRect();
    return Math.max(0, Math.min(n - 1, Math.floor((ev.clientX - r.left - ML) / slot)));
  };
  const hr = hover != null ? rides[hover] : null;

  return (
    <div class="delay-chart rides-chart" ref={box}>
      {W > 0 && n > 0 && hasData && (
        <svg width={W} height={H} role="img" aria-label={t.planner.compare.label}>
          {ticks.map(v => (
            <g key={v} class={v === 0 ? 'zero' : 'grid'}>
              <line x1={ML} x2={W - MR} y1={y(v)} y2={y(v)} />
              <text x={ML - 5} y={y(v) + 3.5} text-anchor="end">{v > 0 ? `+${v}` : num(v)}</text>
            </g>
          ))}
          {rides.map((r, i) => r.trip_id === chosen && (
            <rect key={'c' + i} class="chosen" x={x(i) - slot / 2} y={MT} width={slot} height={H - MT - 18} />
          ))}
          {rides.map((r, i) => {
            const e = est[i];
            return e && e.pm != null && (
              <rect key={'b' + i} class="rband" x={x(i) - 7} y={y(e.mid + e.pm)} width={14}
                    height={Math.max(y(e.mid - e.pm) - y(e.mid + e.pm), 1)} />
            );
          })}
          {rides.map((r, i) => typical[r.trip_id] && (
            <g key={'t' + i} class="typical">
              <line x1={x(i) - 13} x2={x(i) - 13} y1={y(typical[r.trip_id].min)} y2={y(typical[r.trip_id].max)} />
              <line x1={x(i) - 17} x2={x(i) - 9} y1={y(typical[r.trip_id].median)} y2={y(typical[r.trip_id].median)} class="med" />
            </g>
          ))}
          {rides.map((r, i) => est[i] && (
            <circle key={i} cx={x(i)} cy={y(est[i]!.mid)} r={r.trip_id === chosen ? 6 : 4.5} style={{ fill: delayVar(est[i]!.mid) }} />
          ))}
          {rides.map((r, i) => r.last_seen?.delay_min != null && (
            <circle key={'n' + i} class="ring" cx={x(i) + 13} cy={y(r.last_seen.delay_min)} r={4.5} />
          ))}
          {rides.map((r, i) => (
            <g key={'x' + i} class={'rlab' + (r.trip_id === chosen ? ' on' : '')}>
              <text x={x(i)} y={H - 36} text-anchor="middle">{r.departure_expected}</text>
              <text x={x(i)} y={H - 23} text-anchor="middle" class="arr">→ {r.arrival_expected}</text>
            </g>
          ))}
          <AxisTitles x={t.axes.ride} y={t.axes.delayAtDestination} height={H} plot={{ left: ML, right: W - MR, top: MT, bottom: H - MB }} />
          {hover != null && <line class="cross" x1={x(hover)} x2={x(hover)} y1={MT} y2={H - MB} />}
          <rect x={ML} y={MT} width={pw} height={H - MT} fill="transparent" style={{ touchAction: 'pan-y', cursor: 'pointer' }}
                onPointerMove={ev => setHover(at(ev))} onPointerLeave={() => setHover(null)}
                onClick={ev => onPick(rides[at(ev as unknown as PointerEvent)].trip_id)} />
        </svg>
      )}
      {hr && <Tip r={hr} e={est[hover!]} ty={typical[hr.trip_id]} left={x(hover!)} width={W} />}
      {n > 0 && hasData && (
        <div class="delay-chart-legend muted">
          <span><i class="sw dot" />{t.planner.compare.forecast}</span>
          <span><i class="sw ring" />{t.planner.compare.current}</span>
          {nTypical > 0 && <span><i class="sw typ" />{t.planner.compare.typical(nTypical)}</span>}
          <span><i class="sw zero" />{t.planner.compare.timetable}</span>
          <span>{t.planner.compare.hint}</span>
        </div>
      )}
    </div>
  );
}

/** the hovered bus in words, beside the crosshair */
function Tip({ r, e, ty, left, width }: { r: PlanRide; e: { mid: number; pm: number | null } | null; ty?: PlanTypical; left: number; width: number }) {
  const c = t.planner.compare;
  const flip = left > width / 2;
  return (
    <div class="delay-chart-tip" style={flip ? { right: width - left + 10 } : { left: left + 10 }}>
      <div class="strong">{c.departs} {r.departure_expected} · {c.arrives} {r.arrival_expected} <span class="muted">({c.scheduled} {r.arrival_scheduled})</span></div>
      {e ? <div>{c.forecastArrival} <b>{arrivalText(r.estimates[r.estimates.length - 1] ?? { at: r.arrival_expected, p10: null, p90: null })}</b></div> : <div class="muted">{c.noForecast}</div>}
      {r.last_seen?.delay_min != null && <div>{c.currentNow} <b>{signed(r.last_seen.delay_min)} min</b></div>}
      {ty && <div>{c.typicalAt(ty.n)} <b>{signed(ty.median)} min</b> <span class="muted">({num(ty.min)} … {num(ty.max)})</span></div>}
    </div>
  );
}
