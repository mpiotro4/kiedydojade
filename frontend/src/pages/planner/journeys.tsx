import { useEffect, useState } from 'preact/hooks';
import { getJson, query } from '../../shared/api';
import { DelayPill } from '../../shared/components';
import { ago, fmtDelay } from '../../shared/format';
import { t } from '../../shared/i18n';
import type { PlanJourney, PlanRide, PlanUsual, PlanWalk } from '../../shared/types';
import { LineBadge, lineColor, WalkIcon } from './modes';

export const isRide = (l: PlanRide | PlanWalk): l is PlanRide => l.type === 'ride';

/** the stop's full name, with its pole's number, which says where to stand; the metro has stations instead */
export const pole = (p: { name: string; code: string | null }) =>
  !p.code ? p.name : /^\d+$/.test(p.code) ? `${p.name} ${p.code}` : t.planner.station(p.name);

/** expected against the timetable: later, earlier or the same */
function Difference({ j }: { j: PlanJourney }) {
  const d = j.later_min;
  return <span class={'diff ' + (d >= 1 ? 'late' : d <= -1 ? 'early' : 'same')}>{d >= 1 ? t.planner.longer(d) : d <= -1 ? t.planner.shorter(-d) : t.planner.asPlanned}</span>;
}

/** One connection: when, how long by the timetable and in reality, and on what; chosen, also leg by leg. */
export function JourneyCard({ j, on, first, clock, onPick }: { j: PlanJourney; on: boolean; first: boolean; clock: number | null; onPick: () => void }) {
  const inMin = clock == null ? null : Math.floor((j.departure_at - clock) / 60);        // only when leaving now
  const rides = j.legs.filter(isRide);
  return (
    <article class={'journey' + (on ? ' on' : '')}>
      <button class="journey-main" aria-expanded={on} onClick={onPick}>
        <div class="journey-top">
          <span class="journey-times"><b>{j.departure}</b><i>–</i><b>{j.arrival}</b></span>
          <span class="journey-min">{t.planner.minutes(j.duration_min)}</span>
          {rides.length > 0 && inMin != null && inMin < 60 && <span class="journey-in">{inMin <= 0 ? t.planner.leavingNow : t.planner.inMinutes(inMin)}</span>}
        </div>
        <div class="journey-legs">
          {j.legs.map((l, i) => (
            <span key={i} class="journey-leg">
              {i > 0 && <span class="sep" aria-hidden="true">›</span>}
              {isRide(l) ? <LineBadge r={l} /> : <span class="walk-chip"><WalkIcon />{l.duration_min}<span class="sr"> min</span></span>}
            </span>
          ))}
          <span class="journey-sum">{rides.length > 0 ? t.planner.changes(j.changes) : t.planner.walk(j.walk_min)}</span>
        </div>
        {rides.length > 0 && <div class="journey-from">{t.planner.departsFrom} <b>{pole(rides[0].from)}</b></div>}
        {rides.length > 0 && (
          <div class="journey-compare">
            <span>{t.planner.byTimetable} <b>{t.planner.minutes(j.scheduled.duration_min)}</b> <span class="muted">{j.scheduled.departure}–{j.scheduled.arrival}</span></span>
            {j.forecast && <span>{t.planner.expected} <b>{t.planner.minutes(j.duration_min)}</b> <Difference j={j} /></span>}
          </div>
        )}
        {(first || j.tight) && (
          <div class="journey-tags">
            {first && <span class="tag good">{t.planner.earliest}</span>}
            {j.tight && <span class="tag warn">{t.planner.tight}</span>}
          </div>
        )}
      </button>
      {on && <Details j={j} />}
    </article>
  );
}

function Details({ j }: { j: PlanJourney }) {
  const last = j.legs[j.legs.length - 1];
  return (
    <div class="journey-details">
      {j.arrival_p10 && j.arrival_p90 && j.arrival_p10 !== j.arrival_p90 && <p class="journey-range" title={t.planner.rangeTip}>{t.planner.arrivalRange(j.arrival_p10, j.arrival_p90)}</p>}
      <ol class="legs">
        {j.legs.map((l, i) => isRide(l) ? <RideLeg key={i} r={l} last={l === last} /> : <WalkLeg key={i} w={l} />)}
        {!isRide(last) && <li class="leg end"><span class="leg-time"><b>{last.arrival_expected}</b></span><span class="leg-line" /><span class="leg-body"><b>{pole(last.to)}</b></span></li>}
      </ol>
      <Usual j={j} />
    </div>
  );
}

const WalkLeg = ({ w }: { w: PlanWalk }) => (
  <li class="leg walk">
    <span class="leg-time">{w.departure_expected}</span><span class="leg-line" />
    <span class="leg-body"><WalkIcon /> {t.planner.walk(w.duration_min)} <span class="muted">{t.planner.walkTo(pole(w.to))}</span></span>
  </li>
);

function Time({ expected, scheduled }: { expected: string; scheduled: string }) {
  return <><b>{expected}</b>{expected !== scheduled && <s title={t.planner.perTimetable}>{scheduled}</s>}</>;
}

function RideLeg({ r, last }: { r: PlanRide; last: boolean }) {
  const between = r.stops.slice(1, -1);
  const v = r.vehicle;
  return (
    <>
      <li class="leg ride" style={{ '--line-color': lineColor(r) }}>
        <span class="leg-time"><Time expected={r.departure_expected} scheduled={r.departure_scheduled} /></span><span class="leg-line" />
        <div class="leg-body">
          {r.wait_min != null && <div class={'leg-wait' + (r.tight ? ' tight' : '')}>{r.tight ? t.planner.waitTight(r.wait_min) : t.planner.wait(r.wait_min)}</div>}
          <div><b>{pole(r.from)}</b></div>
          <div class="leg-what"><LineBadge r={r} /> <span>{t.planner.towards(r.headsign)}{r.headway_s ? `, ${t.planner.every(r.headway_s)}` : ''}</span></div>
          <div class={'leg-source ' + r.source}>
            {r.source === 'live' && <span class="livedot" />}{t.planner.source[r.source]}
            {r.departure_delay_min != null && <> <DelayPill d={r.departure_delay_min} /></>}
          </div>
          {v && v.last_stop && v.delay_min != null && <div class="muted leg-seen">{t.planner.lastSeen(v.last_stop, fmtDelay(v.delay_min), ago(v.age_s))}</div>}
          {between.length > 0
            ? <details><summary>{t.planner.stops(r.stops.length - 1)}, {t.planner.minutes(r.duration_min)}</summary>
                <ul>{between.map((s, i) => <li key={i}><Time expected={s.expected} scheduled={s.scheduled} /> {pole(s)}</li>)}</ul></details>
            : <div class="muted">{t.planner.stops(1)}, {t.planner.minutes(r.duration_min)}</div>}
        </div>
      </li>
      <li class="leg off" style={{ '--line-color': lineColor(r) }}>
        <span class="leg-time"><Time expected={r.arrival_expected} scheduled={r.arrival_scheduled} /></span><span class="leg-line" />
        <span class="leg-body">{last ? <b>{pole(r.to)}</b> : pole(r.to)}</span>
      </li>
    </>
  );
}

/** how late the last bus or tram of the way usually is where one gets off */
function Usual({ j }: { j: PlanJourney }) {
  const r = j.legs.filter(isRide).filter(l => l.mode !== 'metro').pop();
  const url = r && '/api/plan/usual?' + query({ line: r.line, direction: r.direction_id, stop: r.stop_id, scheduled: r.arrival_scheduled_at });
  const [usual, setUsual] = useState<PlanUsual | null>(null);
  useEffect(() => {
    setUsual(null);
    if (!url) return;
    let gone = false;
    getJson<PlanUsual>(url, true).then(u => { if (!gone) setUsual(u); }).catch(() => {});     // an extra: the rest does without it
    return () => { gone = true; };
  }, [url]);
  if (!r || !usual || !usual.n || usual.median == null) return null;
  return <p class="muted journey-usual"><b>{r.line}</b> · {t.planner.usual(usual.n, fmtDelay(usual.median), fmtDelay(usual.min), fmtDelay(usual.max))}</p>;
}
