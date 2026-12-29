import { useEffect, useMemo, useRef, useState } from 'preact/hooks';
import { getJson, query } from '../../shared/api';
import { Header, mount } from '../../shared/components';
import { warsaw } from '../../shared/format';
import { useInterval } from '../../shared/hooks';
import { t } from '../../shared/i18n';
import { DateTimeInput24 } from '../../shared/timeinput';
import type { Plan, PlanPlace, PlanPlaces } from '../../shared/types';
import { JourneyMap } from './JourneyMap';
import { JourneyCard } from './journeys';
import { EVERY_WAY, OptionsForm, optionsQuery, readOptions, saveOptions } from './options';
import { indexPlaces, remember } from './places';
import { StopPicker } from './StopPicker';
import './planner.css';

const REFRESH_S = 20;
const RETRY_MS = 4000;
const SOON_S = 3600;

// The choice is in the address after "#", so a connection can be bookmarked or sent; that part is never sent to a server.
const hash = () => new URLSearchParams(location.hash.slice(1));
const saved = (k: 'from' | 'to') => hash().get(k) ?? localStorage.getItem('plan.' + k);

/** 'YYYY-MM-DD' as DD.MM */
const dayMonth = (d: string) => `${d.slice(8, 10)}.${d.slice(5, 7)}`;

/** the server says it is busy or not ready yet (429, 503): worth asking again */
const isBusy = (e: Error) => /HTTP (429|503)/.test(e.message);

function App() {
  const [stops, setStops] = useState<PlanPlaces | null>(null);
  const [from, setFrom] = useState<PlanPlace | null>(null);
  const [to, setTo] = useState<PlanPlace | null>(null);
  const [live, setLive] = useState(() => !hash().get('at'));
  const [when, setWhen] = useState(() => hash().get('at') ?? warsaw(new Date()));     // the chosen moment when not live
  const [options, setOptions] = useState(() => readOptions(hash()));
  const [plan, setPlan] = useState<{ key: string; data: Plan } | null>(null);
  const [chosen, setChosen] = useState<string | null>(null);
  const [nowS, setNowS] = useState(() => Date.now() / 1000);
  const [problem, setProblem] = useState('');
  const [loading, setLoading] = useState(false);
  const seq = useRef(0);
  const retry = useRef(0);
  const index = useMemo(() => indexPlaces(stops?.places ?? []), [stops]);

  const loadStops = () => {
    getJson<PlanPlaces>('/api/plan/stops').then(s => {
      const find = (id: string | null) => s.places.find(p => p.id === id) ?? null;
      setProblem('');
      setStops(s);
      setFrom(find(saved('from')));
      setTo(find(saved('to')));
    }).catch(e => {
      setProblem(isBusy(e) ? t.planner.starting : t.planner.stopsError(e));
      if (isBusy(e)) setTimeout(loadStops, RETRY_MS);
    });
  };
  useEffect(loadStops, []);

  // the timetable goes from today a week ahead; a link may ask for another day
  const today = warsaw(new Date()).slice(0, 10), day = when.slice(0, 10);
  const noTimetable = !live && !!stops && (day < today || day > stops.last_day);
  const key = from && to && from.id !== to.id && !noTimetable ? query({ from: from.id, to: to.id, at: live ? null : when, ...optionsQuery(options) }) : '';
  const load = () => {
    clearTimeout(retry.current);
    const n = ++seq.current;
    if (!key) { setLoading(false); return; }
    setLoading(true);
    getJson<Plan>('/api/plan?' + key).then(data => {
      if (n !== seq.current) return;
      setProblem('');
      setPlan({ key, data });
      setNowS(Date.now() / 1000);
      setChosen(c => (data.journeys.some(j => j.id === c) ? c : data.journeys[0]?.id ?? null));
    }).catch(e => {
      if (n !== seq.current) return;
      setProblem(isBusy(e) ? t.planner.busy : t.planner.journeysError(e));
      if (isBusy(e)) retry.current = window.setTimeout(load, RETRY_MS);
    }).finally(() => { if (n === seq.current) setLoading(false); });
  };
  useEffect(() => {
    if (!stops) return;
    history.replaceState(null, '', '#' + query({ from: from?.id, to: to?.id, at: live ? null : when, ...optionsQuery(options) }));
    load();
  }, [stops, key]);
  useEffect(() => saveOptions(options), [options]);
  useInterval(() => { if (live) load(); }, REFRESH_S * 1000, true);

  const pick = (which: 'from' | 'to') => (p: PlanPlace) => {
    remember(p.id);
    // the other end cannot be the same stop: picking it there turns the way round
    if (which === 'from') { if (to?.id === p.id) setTo(from); setFrom(p); } else { if (from?.id === p.id) setFrom(to); setTo(p); }
  };
  useEffect(() => {
    if (from) localStorage.setItem('plan.from', from.id);
    if (to) localStorage.setItem('plan.to', to.id);
  }, [from, to]);

  const data = plan && plan.key === key ? plan.data : null;
  const journey = data?.journeys.find(j => j.id === chosen) ?? null;
  const first = data && data.journeys.length > 1 ? data.journeys.reduce((a, b) => (b.arrival_at < a.arrival_at ? b : a)).id : null;
  const soon = data && data.at_epoch < nowS + SOON_S;      // positions of now say nothing about the evening

  return (
    <div class="plan-page">
      <Header page="planner" title={t.planner.title} />
      <div class="plan-layout">
        <aside class="plan-side">
          <div class="plan-form">
            <div class="plan-stops">
              <StopPicker label={t.planner.from} value={from} index={index} onPick={pick('from')} />
              <StopPicker label={t.planner.to} value={to} index={index} onPick={pick('to')} />
              <button class="swap" onClick={() => { setFrom(to); setTo(from); }} disabled={!from && !to} title={t.planner.swap} aria-label={t.planner.swap}>⇅</button>
            </div>
            <div class="plan-when">
              <div class="seg" role="group" aria-label={t.planner.when}>
                <button class={live ? 'on' : ''} aria-pressed={live} onClick={() => setLive(true)}>{t.planner.now}</button>
                <button class={live ? '' : 'on'} aria-pressed={!live}
                        onClick={() => { if (live) setWhen(warsaw(new Date())); setLive(false); }}>{t.planner.otherTime}</button>
              </div>
              {!live && <DateTimeInput24 value={when} onChange={setWhen} min={today} max={stops?.last_day} />}
            </div>
            <OptionsForm value={options} onChange={setOptions} />
          </div>

          <div class="plan-results" aria-live="polite">
            {key ? <h2 class="plan-head">{live || !data ? t.planner.results : t.planner.resultsFrom(data.at.slice(11), `${data.at.slice(8, 10)}.${data.at.slice(5, 7)}`)}
              {loading && <span class="spin" aria-label={t.planner.refreshing} />}</h2>
              : noTimetable ? <p class="plan-empty">{t.planner.otherDays(dayMonth(today), dayMonth(stops.last_day))}</p>
              : stops && <p class="plan-empty">{t.planner.chooseStops}</p>}
            {problem && <div class="plan-err" role="alert">{problem}</div>}
            {data && !data.forecast && <div class="plan-info">{t.planner.timetableOnly}</div>}
            {data && data.forecast && soon && !data.positions && <div class="plan-info">{t.planner.noPositions}</div>}
            {data && !data.journeys.length && <div class="plan-empty">{t.planner.none}
              {query(optionsQuery(options)) && <> <button type="button" class="link" onClick={() => setOptions(EVERY_WAY)}>{t.planner.resetOptions}</button></>}</div>}
            {data?.journeys.map(j => (
              <JourneyCard key={j.id} j={j} on={j.id === chosen} first={j.id === first} clock={live ? nowS : null} onPick={() => setChosen(j.id)} />
            ))}
          </div>
          <p class="plan-note">{live && t.planner.noteLive(REFRESH_S) + ' '}{t.planner.note}</p>
        </aside>
        <JourneyMap journey={journey} from={from} to={to} places={stops?.places ?? []} onFrom={pick('from')} onTo={pick('to')} />
      </div>
    </div>
  );
}

mount(<App />);
