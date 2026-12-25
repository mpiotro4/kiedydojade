import * as L from 'leaflet';
import { useEffect, useRef, useState } from 'preact/hooks';
import { createMap } from '../../map/map';
import { getJson, query } from '../../shared/api';
import { DelayPill, Header, mount } from '../../shared/components';
import { cssVar, delayVar, delayVarName, textOnDelay } from '../../shared/delay';
import { ago, esc, fmtDelay, warsaw } from '../../shared/format';
import { useInterval } from '../../shared/hooks';
import { t } from '../../shared/i18n';
import type { Plan, PlanRide, PlanStops, PlanTypical, PlanTypicals } from '../../shared/types';
import { RidesChart } from './RidesChart';
import './planner.css';
import { DateTimeInput24 } from '../../shared/timeinput';

const saved = (k: string) => localStorage.getItem('plan.' + k) ?? '';
const save = (k: string, v: string) => localStorage.setItem('plan.' + k, v);

function App() {
  const [stops, setStops] = useState<PlanStops | null>(null);
  const [from, setFrom] = useState(saved('from'));
  const [to, setTo] = useState(saved('to'));
  const [live, setLive] = useState(true);
  const [when, setWhen] = useState(() => warsaw(new Date()));     // the chosen moment when not live
  const [plan, setPlan] = useState<Plan | null>(null);
  const [chosen, setChosen] = useState<string | null>(null);      // trip_id shown on the map
  const [nowS, setNowS] = useState(() => Date.now() / 1000);
  const [err, setErr] = useState('');
  const [loading, setLoading] = useState(false);
  const seq = useRef(0);

  useEffect(() => {
    getJson<PlanStops>('/api/plan/stops').then(s => {
      setStops(s);
      const names = s.stops.filter(x => x.reachable.length).map(x => x.name);
      const f = names.includes(from) ? from : names[0] ?? '';
      const reach = s.stops.find(x => x.name === f)?.reachable ?? [];
      setFrom(f);
      setTo(reach.includes(to) ? to : reach[0] ?? '');
    }).catch(e => setErr(t.planner.stopsError(e.message)));
  }, []);

  const load = () => {
    if (!from || !to) return;
    const n = ++seq.current;
    setLoading(true);
    getJson<Plan>('/api/plan?' + query({ from, to, at: live ? null : when })).then(p => {
      if (n !== seq.current) return;
      setErr('');
      setPlan(p);
      setNowS(Date.now() / 1000);
      setChosen(c => (p.rides.some(r => r.trip_id === c) ? c : p.rides[0]?.trip_id ?? null));
    }).catch(e => { if (n === seq.current) setErr(t.planner.ridesError(e.message)); })
      .finally(() => { if (n === seq.current) setLoading(false); });
  };

  useEffect(() => { if (from) save('from', from); if (to) save('to', to); load(); }, [from, to, live, when]);
  useInterval(() => { if (live) load(); }, 15000, true);

  const reachable = stops?.stops.find(s => s.name === from)?.reachable ?? [];
  const fromNames = stops?.stops.filter(s => s.reachable.length).map(s => s.name) ?? [];
  const pickFrom = (f: string) => {
    const reach = stops?.stops.find(s => s.name === f)?.reachable ?? [];
    setFrom(f);
    setTo(cur => (reach.includes(cur) ? cur : reach[0] ?? ''));
  };
  // the way back exists only if the end stop leads to the start one
  const canSwap = !!stops?.stops.find(s => s.name === to)?.reachable.includes(from);
  const swap = () => { if (canSwap) { const f = from; setFrom(to); setTo(f); } };
  const ride = plan?.rides.find(r => r.trip_id === chosen) ?? null;
  const clock = live ? nowS : plan?.at_epoch ?? nowS;

  return (
    <div class="plan-page">
      <Header page="planner" title="Kiedy dojedzie?" />
      <div class="plan-layout">
        <aside class="plan-side">
          <div class="plan-form">
            <div class="plan-stops">
              <label>{t.planner.from}
                <select value={from} onChange={e => pickFrom(e.currentTarget.value)} disabled={!stops}>
                  {fromNames.map(n => <option key={n} value={n}>{n}</option>)}
                </select>
              </label>
              <button class="swap" onClick={swap} disabled={!canSwap}
                      title={canSwap ? t.planner.swapTip : t.planner.noWayBack}
                      aria-label={t.planner.swap}>⇅</button>
              <label>{t.planner.to}
                <select value={to} onChange={e => setTo(e.currentTarget.value)} disabled={!stops}>
                  {reachable.map(n => <option key={n} value={n}>{n}</option>)}
                </select>
              </label>
            </div>
            <div class="plan-when">
              <div class="seg" role="group" aria-label={t.planner.when}>
                <button class={live ? 'on' : ''} aria-pressed={live} onClick={() => setLive(true)}>{t.planner.now}</button>
                <button class={live ? '' : 'on'} aria-pressed={!live}
                        onClick={() => { if (live) setWhen(warsaw(new Date())); setLive(false); }}>{t.planner.otherTime}</button>
              </div>
              {!live && <DateTimeInput24 value={when} onChange={setWhen} />}
            </div>
          </div>

          <div class="plan-results">
            <div class="plan-head">
              {plan && plan.from === from && plan.to === to
                ? <>{live ? t.planner.nextBuses : t.planner.nextBusesFrom(plan.at.slice(11), `${plan.at.slice(8, 10)}.${plan.at.slice(5, 7)}`)}</>
                : <span class="muted">{stops ? t.planner.chooseStops : t.common.loading}</span>}
              {loading && <span class="spin" aria-label={t.planner.refreshing} />}
            </div>
            {err && <div class="plan-err">{err}</div>}
            {plan && plan.rides.length === 0 && (
              <div class="plan-empty">{t.planner.noRides}</div>
            )}
            {plan?.rides.map(r => (
              <RideCard key={r.trip_id} r={r} on={r.trip_id === chosen} clock={clock} onPick={() => setChosen(r.trip_id)} />
            ))}
          </div>

          {plan && plan.from === from && plan.to === to && <CompareSection plan={plan} chosen={chosen} onPick={setChosen} live={live} />}

          <p class="plan-note">
            {t.planner.note(stops?.line ?? '134')}{live && ' ' + t.planner.refreshed(15)}
          </p>
        </aside>
        <RideMap ride={ride} />
      </div>
    </div>
  );
}

/** For choosing a bus: the next buses side by side by their delay at B (see RidesChart), with the typical delays from earlier days. */
function CompareSection({ plan, chosen, onPick, live }: { plan: Plan; chosen: string | null; onPick: (id: string) => void; live: boolean }) {
  const [typical, setTyped] = useState<Record<string, PlanTypical>>({});
  const seq = useRef(0);
  const ids = plan.rides.map(r => r.trip_id).join(',');
  useEffect(() => {
    if (!ids) { setTyped({}); return; }
    const n = ++seq.current;
    const q = new URLSearchParams({ from: plan.from, to: plan.to });
    ids.split(',').forEach(id => q.append('trip_id', id));
    if (!live) q.set('at', plan.at);
    getJson<PlanTypicals>('/api/plan/typical?' + q)
      .then(d => { if (n === seq.current) setTyped(Object.fromEntries(d.runs.map(r => [r.trip_id, r.typical]))); })
      .catch(() => { if (n === seq.current) setTyped({}); });     // the chart works without the history
  }, [ids, plan.from, plan.to, live ? '' : plan.at]);
  if (plan.rides.length < 1) return null;
  return (
    <section class="compare">
      <h2>{t.planner.compare.title(plan.to)}</h2>
      <RidesChart rides={plan.rides} chosen={chosen} typical={typical} onPick={onPick} />
    </section>
  );
}

function RideCard({ r, on, clock, onPick }: { r: PlanRide; on: boolean; clock: number; onPick: () => void }) {
  const inMin = Math.round((r.departure_at - clock) / 60);
  const depMoved = r.departure_expected !== r.departure_scheduled;
  const arrMoved = r.arrival_expected !== r.arrival_scheduled;
  return (
    <button class={'ride' + (on ? ' on' : '')} aria-pressed={on} onClick={onPick}>
      <div class="ride-top">
        <span class="line-badge">{r.line}</span>
        <span class="ride-dir">→ {r.headsign}</span>
        <span class="ride-in">{inMin <= 0 ? t.planner.leavingNow : inMin < 60 ? t.planner.inMinutes(inMin) : ''}</span>
      </div>
      <div class="ride-times">
        <div class="ride-t">
          <small>{t.planner.departure}</small>
          <b>{r.departure_expected}</b>
          {depMoved && <s title={t.planner.perTimetable}>{r.departure_scheduled}</s>}
        </div>
        <div class="ride-mid">
          <span>{r.duration_min} min</span>
          <i />
          <small>{t.planner.stops(r.stop_count)}</small>
        </div>
        <div class="ride-t end">
          <small>{t.planner.arrival}</small>
          <b>{r.arrival_expected}</b>
          {arrMoved && <s title={t.planner.perTimetable}>{r.arrival_scheduled}</s>}
        </div>
      </div>
      <div class="ride-foot">
        {r.source === 'live'
          ? <span class="ride-live"><span class="livedot" />{t.planner.live}
              {r.last_seen && <span class="muted"> · {t.planner.lastSeen(r.last_seen.stop, ago(r.last_seen.ago_s))}</span>}
            </span>
          : <span class="muted">{r.source === 'forecast' ? t.planner.notOnTheRoad : t.planner.notMeasured}</span>}
      </div>
      {r.estimates.length > 0 && <Estimates r={r} />}
    </button>
  );
}

/** The arrival at B as each model estimates it, each with its range; hover a name for how it works. */
function Estimates({ r }: { r: PlanRide }) {
  return (
    <div class="ride-est">
      <small>{t.planner.estimatesTitle(r.to_stop)}</small>
      {r.estimates.map(e => {
        const m = t.planner.models[e.model];
        return (
          <div class="est-row" key={e.model}>
            <span class="est-name" title={m ? `${m.how} (${e.model})` : undefined}>{m?.name ?? e.model}</span>
            <span class="pill" style={{ background: delayVar(e.delay_min), color: textOnDelay(e.delay_min) }}>{t.common.about(e.at)}</span>
            {e.p10 && e.p90 && <span class="est-pm" title={t.planner.rangeTip}>{e.p10}–{e.p90}</span>}
          </div>
        );
      })}
    </div>
  );
}

/** The chosen ride on the map: its route from A to B, the stops, and the bus where it is now. */
function RideMap({ ride }: { ride: PlanRide | null }) {
  const el = useRef<HTMLDivElement>(null);
  const map = useRef<L.Map | null>(null);
  const layer = useRef<L.LayerGroup | null>(null);
  const fitted = useRef<string | null>(null);

  useEffect(() => {
    map.current = createMap(el.current!);
    layer.current = L.layerGroup().addTo(map.current);
    const ro = new ResizeObserver(() => map.current?.invalidateSize());
    ro.observe(el.current!);
    return () => { ro.disconnect(); map.current?.remove(); };
  }, []);

  useEffect(() => {
    const g = layer.current!;
    g.clearLayers();
    if (!ride || ride.path.length < 2) return;
    const link = cssVar('--link'), bg = cssVar('--bg'), fg = cssVar('--fg');
    L.polyline(ride.path, { color: bg, weight: 9, opacity: 0.9 }).addTo(g);
    const route = L.polyline(ride.path, { color: link, weight: 5 }).addTo(g);
    const small = el.current!.clientHeight < 350;       // the strip on a phone: labels above and below, less margin
    ride.stops.forEach((s, i) => {
      const end = i === 0 || i === ride.stops.length - 1;
      const m = L.circleMarker([s.lat, s.lon], {
        radius: end ? 7 : 4, color: end ? fg : link, weight: end ? 3 : 2, fillColor: bg, fillOpacity: 1,
      }).addTo(g);
      m.bindTooltip(`${esc(s.name)} <span class="muted">${esc(s.scheduled)}</span>`,
        end ? { permanent: true, direction: small ? (s.lat >= ride.stops[i === 0 ? ride.stops.length - 1 : 0].lat ? 'top' : 'bottom') : i === 0 ? 'left' : 'right', className: 'stop-tip end' } : { className: 'stop-tip' });
    });
    if (ride.bus) {
      const d = ride.arrival_delay_min;
      L.circleMarker([ride.bus.lat, ride.bus.lon], {
        radius: 10, color: bg, weight: 3, fillColor: cssVar(delayVarName(d)), fillOpacity: 1,
      }).addTo(g).bindTooltip(`${esc(ride.line)} → ${esc(ride.headsign)}<br>${esc(fmtDelay(d))} · ${esc(t.planner.positionAge(ago(ride.bus.age_s)))}`,
        { direction: 'top', className: 'stop-tip' });
    }
    if (fitted.current !== ride.trip_id) {         // keep the user's zoom while the same ride refreshes
      fitted.current = ride.trip_id;
      const b = route.getBounds();
      if (ride.bus) b.extend([ride.bus.lat, ride.bus.lon]);
      map.current!.fitBounds(b, { padding: small ? [60, 42] : [60, 60], maxZoom: 16 });
    }
  }, [ride]);

  return <div class="plan-map map" ref={el} />;
}

mount(<App />);
