import { useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks';
import { getJson, query } from '../../shared/api';
import { DelayLegend, DelayPill, Header, LiveToggle, mount, Stat, Stats, StatusItem, StatusStrip, TableBox } from '../../shared/components';
import { fmtDelay, plural, shortTrip, warsaw } from '../../shared/format';
import { useInterval } from '../../shared/hooks';
import type { Schedule, ScheduleOptions, ScheduleRow } from '../../shared/types';
import './schedule.css';

/** the chosen line, direction and stop: what the board is for */
interface Pick { line: string; direction: string; stop: string }

/** keep the previous choice when the new list still has it, otherwise the first item */
const keep = (prev: string, values: string[]) => (values.includes(prev) ? prev : values[0] ?? '');

function App() {
  const [live, setLive] = useState(true);
  const [now, setNow] = useState(() => warsaw(new Date()));        // the clock, for live
  const [date, setDate] = useState(now.slice(0, 10));
  const [time, setTime] = useState(now.slice(11, 16));
  const [options, setOptions] = useState<ScheduleOptions | null>(null);
  const [lineReq, setLineReq] = useState('');                     // the line asked for; '' = the server's first
  const [pick, setPick] = useState<Pick>({ line: '', direction: '', stop: '' });
  const [board, setBoard] = useState<Schedule | null>(null);
  const [err, setErr] = useState('');
  const scrollNext = useRef(true);                                 // bring the nearest trip into view after the next load
  const seq = useRef(0);

  const at = live ? now : `${date}T${time || '00:00'}`;
  const day = at.slice(0, 10);

  // the selectors' choices depend on the line and the day (another day may have other stops)
  useEffect(() => {
    getJson<ScheduleOptions>('/api/schedule/options?' + query({ line: lineReq, date: day })).then(o => {
      setOptions(o);
      setPick(p => {
        const line = o.line;
        const direction = keep(p.direction, o.directions.map(d => d.id));
        const stops = o.directions.find(d => d.id === direction)?.stops ?? [];
        return { line, direction, stop: keep(p.stop, stops.map(s => s.stop_id)) };
      });
    }).catch(e => setErr('nie można pobrać danych: ' + e));
  }, [lineReq, day]);

  useEffect(() => {
    if (!options) return;
    const n = ++seq.current;
    if (!pick.stop) { setBoard(null); return; }
    getJson<Schedule>('/api/schedule?' + query({ ...pick, at })).then(s => {
      if (n !== seq.current) return;                               // a newer request came first
      setErr('');
      if (!live && s.next_index !== board?.next_index) scrollNext.current = true;
      setBoard(s);
    }).catch(e => setErr('nie można pobrać danych: ' + e));
  }, [options, pick.line, pick.direction, pick.stop, at]);

  useInterval(() => { if (live) setNow(warsaw(new Date())); }, 15000, true);

  const choose = (change: Partial<Pick>) => { scrollNext.current = true; setPick(p => ({ ...p, ...change })); };
  const toggleLive = () => {
    scrollNext.current = true;
    if (!live) { const w = warsaw(new Date()); setNow(w); setDate(w.slice(0, 10)); setTime(w.slice(11, 16)); }
    setLive(!live);
  };
  const stopsOf = (direction: string) => options?.directions.find(d => d.id === direction)?.stops ?? [];

  const lineSelect = (
    <label>Linia <select value={pick.line} onChange={e => { scrollNext.current = true; setLineReq(e.currentTarget.value); }}>
      {options?.lines.map(l => <option key={l} value={l}>{l}</option>)}
    </select></label>
  );
  const shown = board && pick.stop ? board : null;

  return (
    <div class="sched-page">
      <Header page="schedule" title="Rozkład jazdy" />
      <StatusStrip>
        <span class="status-item"><LiveToggle on={live} onToggle={toggleLive} dotTitle="czerwona: bieżący czas, szara: wybrana chwila" /></span>
        {shown && <StatusItem>{shown.date} ({shown.weekday})</StatusItem>}
        {shown && <StatusItem>wybrana chwila {shown.at.slice(11)}{live ? ', odświeżana co 15 s' : ''}</StatusItem>}
        {shown && <StatusItem>{shown.rows.length} {plural(shown.rows.length, 'kurs', 'kursy', 'kursów')} na przystanku</StatusItem>}
        {err && <StatusItem level="bad">{err}</StatusItem>}
      </StatusStrip>

      <div class="sched-layout">
        <aside class="sched-side">
          <div class="controls stacked">
            {lineSelect}
            <label>Kierunek <select value={pick.direction} onChange={e => {
              const direction = e.currentTarget.value;
              choose({ direction, stop: keep(pick.stop, stopsOf(direction).map(s => s.stop_id)) });
            }}>
              {options?.directions.map(d => <option key={d.id} value={d.id}>→ {d.headsign}</option>)}
            </select></label>
            <label>Przystanek <select value={pick.stop} onChange={e => choose({ stop: e.currentTarget.value })}>
              {stopsOf(pick.direction).map(s => <option key={s.stop_id} value={s.stop_id}>{s.name}</option>)}
            </select></label>
            <div class="when">
              <label>Data <input type="date" value={live ? now.slice(0, 10) : date} disabled={live}
                                 onChange={e => { scrollNext.current = true; setDate(e.currentTarget.value); }} /></label>
              <label>Godzina <input type="time" value={live ? now.slice(11, 16) : time} disabled={live}
                                    onChange={e => { scrollNext.current = true; setTime(e.currentTarget.value); }} /></label>
            </div>
            {live && <div class="muted hint">Wyłącz „Na żywo”, aby wybrać inną datę i godzinę.</div>}
          </div>
          {shown && <Summary s={shown} />}
          <DelayLegend><span>▶ najbliższy kurs · szare wiersze: już po wybranej chwili</span></DelayLegend>
          <div class="help">
            <b>Jak czytać.</b> „Rozkład” to godzina odjazdu z wybranego przystanku według rozkładu (na ostatnim przystanku: przyjazdu).
            „Rzeczywiście” to godzina, o której autobus faktycznie odjechał, ustalona z jego pozycji GPS; puste oznacza, że nic nie zmierzono
            (kurs jeszcze się nie odbył albo kolektor go nie zarejestrował). „Prognoza” pokaże przewidywaną godzinę z zakresem, gdy powstanie model.
            Godziny po północy mają przy sobie „+1 dzień”. Rozkład pochodzi z zapisanych kopii dnia: dla dat spoza zapisanego okresu nie ma danych.
          </div>
        </aside>

        <main class="sched-main">
          <div class="board-head">
            <div class="board-title">
              {shown ? <><span class="line-badge">{shown.line}</span> → {shown.headsign || ''} <span class="muted">· {shown.stop_name}</span></>
                : <span class="muted">{options ? 'Wybierz linię, kierunek i przystanek' : 'ładowanie…'}</span>}
            </div>
            {shown && shown.rows.length > 0 && (
              <button class="jump" onClick={() => { scrollNext.current = true; setBoard({ ...shown }); }}>▶ najbliższy kurs</button>
            )}
          </div>
          <Board s={pick.stop ? board : null} loaded={!!options} scrollNext={scrollNext} />
        </main>
      </div>
    </div>
  );
}

function Summary({ s }: { s: Schedule }) {
  const m = s.summary;
  const tiles: [string, string | number][] = [
    ['kursów w rozkładzie', m.trips],
    ['zarejestrowano', `${m.measured}${m.trips ? ` (${Math.round(100 * m.measured / m.trips)}%)` : ''}`],
    ['średnie opóźnienie', m.mean_delay_min == null ? '–' : fmtDelay(m.mean_delay_min)],
    ['największe', m.max_delay_min == null ? '–' : fmtDelay(m.max_delay_min)],
  ];
  return <Stats>{tiles.map(([k, v]) => <Stat key={k} label={k} value={v} />)}</Stats>;
}

const COLS = 7;

/** The day's trips at the stop, grouped by hour; the nearest one marked and, when asked, scrolled into view. */
function Board({ s, loaded, scrollNext }: { s: Schedule | null; loaded: boolean; scrollNext: { current: boolean } }) {
  const body = useRef<HTMLTableSectionElement>(null);
  useLayoutEffect(() => {
    if (!s || !scrollNext.current) return;
    scrollNext.current = false;
    const el = body.current?.querySelector('tr.next') ?? body.current?.querySelector('tr:last-child');
    el?.scrollIntoView({ block: 'center' });
  }, [s]);

  let rows;
  if (!s) rows = loaded ? <Empty>Brak rozkładu zapisanego dla tej daty.</Empty> : null;
  else if (!s.rows.length) rows = <Empty>Brak kursów na tym przystanku w wybranym dniu.</Empty>;
  else {
    rows = [];
    let hour: string | null = null;
    s.rows.forEach((r, i) => {
      const h = r.scheduled.slice(0, 2) + (r.day_offset ? ' (+1 dzień)' : '');
      if (h !== hour) { hour = h; rows.push(<tr key={'h' + i} class="hour"><th colSpan={COLS}>{h}:00</th></tr>); }
      rows.push(<BoardRow key={r.trip_id + i} r={r} past={i < s.next_index} next={i === s.next_index} />);
    });
  }
  return (
    <TableBox tall><table class="data board">
      <thead><tr><th>Rozkład</th><th>Rzeczywiście</th><th>Opóźnienie</th><th title="przewidywana godzina; modelu prognozy jeszcze nie ma">Prognoza</th>
        <th>Brygada</th><th>Kierunek</th><th>Kurs</th></tr></thead>
      <tbody ref={body}>{rows}</tbody>
    </table></TableBox>
  );
}

const Empty = ({ children }: { children: string }) => <tr><td colSpan={COLS} class="empty">{children}</td></tr>;

function BoardRow({ r, past, next }: { r: ScheduleRow; past: boolean; next: boolean }) {
  return (
    <tr class={next ? 'next' : past ? 'past' : ''}>
      <td class="t">{r.scheduled}{r.day_offset ? <> <small>+1 dzień</small></> : null}</td>
      <td>{r.actual ? <>{r.actual} <span class="muted">{r.method ?? ''}</span></> : past ? <span class="nodata">brak danych</span> : null}</td>
      <td><DelayPill d={r.delay_min} empty="" /></td>
      <td>{r.forecast ? <>{r.forecast.at} <span class="muted">({r.forecast.p10 ?? '?'}–{r.forecast.p90 ?? '?'})</span></> : <span class="muted">–</span>}</td>
      <td>{r.brigade}</td><td>{r.headsign}</td><td class="muted">{shortTrip(r.trip_id)}</td>
    </tr>
  );
}

mount(<App />);
