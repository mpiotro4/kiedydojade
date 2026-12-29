import { delayVar } from '../../shared/delay';
import { fmtDelay, hm, num } from '../../shared/format';
import { t } from '../../shared/i18n';
import type { LineDay, LineRun } from '../../shared/types';

// Every brigade of a line through the day, a row each on one time and delay scale; a click opens that brigade.

const H = 48;

/** whole hours between the two times, every one, or every 2nd, 3rd… so that about six are labelled */
function hours(from: number, to: number) {
  const step = 60 * Math.max(1, Math.ceil((to - from) / 360));
  const out: number[] = [];
  for (let m = Math.ceil(from / step) * step; m <= to; m += step) out.push(m);
  return out;
}

export function LineOverview({ day, onPick }: { day: LineDay; onPick: (run: LineRun) => void }) {
  const all = day.runs.flatMap(r => r.trips.flatMap(tr => tr.stops));
  const from = Math.min(...all.map(s => s.t)), to = Math.max(from + 1, ...all.map(s => s.t));
  const lo = Math.min(-2, ...all.map(s => s.delay_min)), hi = Math.max(6, ...all.map(s => s.delay_min));
  const x = (m: number) => (1000 * (m - from)) / (to - from);
  const y = (d: number) => 2 + ((H - 4) * (hi - d)) / (hi - lo);
  const ticks = hours(from, to);

  return (
    <div class="line-runs">
      <div class="line-runs-axis" aria-hidden="true">
        {ticks.map(m => <span key={m} style={{ left: `${x(m) / 10}%` }}>{hm(m % 1440)}</span>)}
      </div>
      {day.runs.map(r => {
        const stops = r.trips.flatMap(tr => tr.stops);
        const mean = stops.reduce((a, s) => a + s.delay_min, 0) / stops.length;
        const max = Math.max(...stops.map(s => s.delay_min));
        return (
          <button type="button" class="line-run" key={`${r.brigade}/${r.vehicle}`} onClick={() => onPick(r)}>
            <span class="line-run-head">
              <b>{t.bus.brigadeName(r.brigade)}</b>
              <span class="muted">{t.bus.vehicleName(r.vehicle)} · {stops[0].actual.slice(0, 5)}–{stops[stops.length - 1].actual.slice(0, 5)}</span>
              <span class="line-run-nums">{t.bus.meanMax(fmtDelay(mean), fmtDelay(max))}</span>
            </span>
            {/* stretched to the row's width; the strokes keep their thickness */}
            <svg viewBox={`0 0 1000 ${H}`} preserveAspectRatio="none" aria-hidden="true">
              {ticks.map(m => <line key={m} class="hour" x1={x(m)} x2={x(m)} y1={0} y2={H} />)}
              <line class="zero" x1={0} x2={1000} y1={y(0)} y2={y(0)} />
              {r.trips.flatMap((tr, i) => tr.stops.slice(1).map((s, k) => (
                <line key={i + '-' + k} class="delay" x1={x(tr.stops[k].t)} y1={y(tr.stops[k].delay_min)}
                      x2={x(s.t)} y2={y(s.delay_min)} style={{ stroke: delayVar(s.delay_min) }} />
              )))}
            </svg>
          </button>
        );
      })}
      <p class="muted line-runs-note">{t.bus.overviewNote(num(Math.round(lo)), num(Math.round(hi)))}</p>
    </div>
  );
}
