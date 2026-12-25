import { useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks';
import { getJson, query } from '../../shared/api';
import { clock, DelayLegend, DelayPill, Header, isDev, LiveToggle, methodNote, mount, Stat, Stats, StatusItem, StatusStrip, TableBox, viewPath } from '../../shared/components';
import { forecastHit, ForecastTime, HitMark } from '../../shared/forecast';
import { fmtDelay, shortTrip, warsaw } from '../../shared/format';
import { t } from '../../shared/i18n';
import { useInterval } from '../../shared/hooks';
import type { Schedule, ScheduleOptions, ScheduleRow } from '../../shared/types';
import './schedule.css';
import { DateInput24, TimeInput24 } from '../../shared/timeinput';
import { useRetention } from '../../shared/retention';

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
  const kept = useRetention();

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
    }).catch(e => setErr(t.common.loadError(e)));
  }, [lineReq, day]);

  useEffect(() => {
    if (!options) return;
    const n = ++seq.current;
    if (!pick.stop) { setBoard(null); return; }
    // the public address forecasts only today and yesterday
    getJson<Schedule>((isDev ? '/api/dev/schedule?' : '/api/schedule?') + query({ ...pick, at })).then(s => {
      if (n !== seq.current) return;                               // a newer request came first
      setErr('');
      if (!live && s.next_index !== board?.next_index) scrollNext.current = true;
      setBoard(s);
    }).catch(e => setErr(t.common.loadError(e)));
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
    <label>{t.common.line} <select value={pick.line} onChange={e => { scrollNext.current = true; setLineReq(e.currentTarget.value); }}>
      {options?.lines.map(l => <option key={l} value={l}>{l}</option>)}
    </select></label>
  );
  const shown = board && pick.stop ? board : null;

  return (
    <div class="sched-page">
      <Header page="schedule" title={t.schedule.title} />
      <StatusStrip>
        <span class="status-item"><LiveToggle on={live} onToggle={toggleLive} dotTitle={t.schedule.liveDotTitle} /></span>
        {shown && <StatusItem>{shown.date} ({shown.weekday})</StatusItem>}
        {shown && <StatusItem>{t.schedule.moment(shown.at.slice(11), live)}</StatusItem>}
        {shown && <StatusItem>{t.schedule.tripsAtStop(shown.rows.length)}</StatusItem>}
        {kept && <StatusItem>{t.retention.history(kept.days)}</StatusItem>}
        {kept && <StatusItem wide>{t.retention.forecasts(kept.forecasts_days)}</StatusItem>}
        {err && <StatusItem level="bad">{err}</StatusItem>}
      </StatusStrip>

      <div class="sched-layout">
        <aside class="sched-side">
          <div class="controls stacked">
            {lineSelect}
            <label>{t.common.direction} <select value={pick.direction} onChange={e => {
              const direction = e.currentTarget.value;
              choose({ direction, stop: keep(pick.stop, stopsOf(direction).map(s => s.stop_id)) });
            }}>
              {options?.directions.map(d => <option key={d.id} value={d.id}>→ {d.headsign}</option>)}
            </select></label>
            <label>{t.schedule.stop} <select value={pick.stop} onChange={e => choose({ stop: e.currentTarget.value })}>
              {stopsOf(pick.direction).map(s => <option key={s.stop_id} value={s.stop_id}>{s.name}</option>)}
            </select></label>
            <div class={'when' + (live ? ' off' : '')}>
              <label>{t.schedule.date} <DateInput24 value={live ? now.slice(0, 10) : date} disabled={live}
                                 onChange={v => { scrollNext.current = true; setDate(v); }} /></label>
              <label>{t.schedule.time} <TimeInput24 value={live ? now.slice(11, 16) : time} disabled={live}
                                    onChange={v => { scrollNext.current = true; setTime(v); }} /></label>
            </div>
            {live && <div class="muted hint">{t.schedule.liveHint}</div>}
          </div>
          {shown && <Summary s={shown} />}
          <DelayLegend><span>{t.schedule.legendNote}</span></DelayLegend>
          <div class="help"><b>{t.schedule.helpTitle}</b> {t.schedule.help}</div>
        </aside>

        <main class="sched-main">
          <div class="board-head">
            <div class="board-title">
              {shown ? <><span class="line-badge">{shown.line}</span> → {shown.headsign || ''} <span class="muted">· {shown.stop_name}</span></>
                : <span class="muted">{options ? t.schedule.choose : t.common.loading}</span>}
            </div>
            {shown && shown.rows.length > 0 && (
              <button class="jump" onClick={() => { scrollNext.current = true; setBoard({ ...shown }); }}>{t.schedule.nearest}</button>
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
    [t.schedule.tripsInSchedule, m.trips],
    [t.schedule.measured, `${m.measured}${m.trips ? ` (${Math.round(100 * m.measured / m.trips)}%)` : ''}`],
    [t.schedule.meanDelay, m.mean_delay_min == null ? '–' : fmtDelay(m.mean_delay_min)],
    [t.schedule.maxDelay, m.max_delay_min == null ? '–' : fmtDelay(m.max_delay_min)],
  ];
  return <Stats>{tiles.map(([k, v]) => <Stat key={k} label={k} value={v} />)}</Stats>;
}

const COLS = isDev ? 8 : 7;

/** The day's trips at the stop, grouped by hour; the nearest one marked and, when asked, scrolled into view. */
function Board({ s, loaded, scrollNext }: { s: Schedule | null; loaded: boolean; scrollNext: { current: boolean } }) {
  const body = useRef<HTMLTableSectionElement>(null);
  useLayoutEffect(() => {
    if (!s || !scrollNext.current) return;
    scrollNext.current = false;
    const el = body.current?.querySelector('tr.next') ?? body.current?.querySelector('tr:last-child');
    // the board's own box only: the page stays where it is (on a phone the board is below the choices)
    const box = el?.closest('.table-box');
    if (el && box) box.scrollTop += el.getBoundingClientRect().top - box.getBoundingClientRect().top - (box.clientHeight - el.clientHeight) / 2;
  }, [s]);

  let rows;
  if (!s) rows = loaded ? <Empty>{t.schedule.noSchedule}</Empty> : null;
  else if (!s.rows.length) rows = <Empty>{t.schedule.noTrips}</Empty>;
  else {
    rows = [];
    let hour: string | null = null;
    s.rows.forEach((r, i) => {
      const h = r.scheduled.slice(0, 2) + (r.day_offset ? ` (${t.schedule.nextDay})` : '');
      if (h !== hour) { hour = h; rows.push(<tr key={'h' + i} class="hour"><th colSpan={COLS}>{h}:00</th></tr>); }
      rows.push(<BoardRow key={r.trip_id + i} r={r} date={s.date} past={i < s.next_index} next={i === s.next_index} />);
    });
  }
  return (
    <TableBox tall><table class="data board">
      <thead><tr><th>{t.common.scheduled}</th><th>{t.live.colActual}</th>
        <th title={t.common.forecastRangeTitle}>{t.common.forecast}</th><th title={t.live.vsTimetableTitle}><span class="wide">{t.live.vsTimetable}</span><span class="narrow-only">{t.common.delay}</span></th>
        <th class="wide" title={t.live.enRouteTitle}>{t.live.enRoute}</th>
        <th class="wide">{t.common.brigade}</th><th class="wide">{t.common.direction}</th>{isDev && <th class="wide">{t.common.trip}</th>}</tr></thead>
      <tbody ref={body}>{rows}</tbody>
    </table></TableBox>
  );
}

const Empty = ({ children }: { children: string }) => <tr><td colSpan={COLS} class="empty">{children}</td></tr>;

function BoardRow({ r, date, past, next }: { r: ScheduleRow; date: string; past: boolean; next: boolean }) {
  const f = r.forecast;
  // a late bus: its time is gone, but it is still on its way and has a forecast
  const late = past && !r.actual && !!f;
  return (
    <tr class={next ? 'next' : past && !late ? 'past' : ''}>
      <td class="t">{r.scheduled}{r.day_offset ? <> <small>{t.schedule.nextDay}</small></> : null}</td>
      <td>{r.actual ? <>{clock(r.actual)}{methodNote(r.method) && <div class="muted sub">{r.method}</div>}</>
        : past && !late ? <span class="nodata">{t.schedule.noData}</span> : null}</td>
      <td>{f ? <ForecastTime f={f} scheduled={r.scheduled}>{' '}
        <HitMark hit={r.actual ? forecastHit(f, r.actual) : null} /></ForecastTime> : <span class="muted">–</span>}</td>
      <td><DelayPill d={r.delay_min} empty="" />
        {r.en_route_min != null && <div class="narrow-only muted sub">{t.live.enRoute}<br />{fmtDelay(r.en_route_min)}</div>}</td>
      <td class="wide"><DelayPill d={r.en_route_min} empty="" />
        {r.en_route_from && <div class="muted sub">{t.live.sinceShort(r.en_route_from)}</div>}</td>
      <td class="wide">{r.vehicle
        ? <a href={viewPath('/autobus?') + query({ vehicle: r.vehicle, date })} title={t.bus.dayLinkTitle}>{r.brigade}</a> : r.brigade}</td>
      <td class="wide">{r.headsign}</td>{isDev && <td class="muted wide">{shortTrip(r.trip_id)}</td>}
    </tr>
  );
}

mount(<App />);
