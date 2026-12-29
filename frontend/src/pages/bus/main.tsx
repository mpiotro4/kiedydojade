import { useEffect, useState } from 'preact/hooks';
import { getJson, query } from '../../shared/api';
import { DelayPill, Header, isDev, mount, Section, Stat, Stats, StatusItem, StatusStrip, TableBox } from '../../shared/components';
import { fmtDelay, hm, shortTrip } from '../../shared/format';
import { t } from '../../shared/i18n';
import { useRetention } from '../../shared/retention';
import { useInterval } from '../../shared/hooks';
import { DataTable, type Col } from '../../shared/table';
import type { DayRun, DayTrip, DayVehicles, LineDay, VehicleDay } from '../../shared/types';
import { DayChart, dayExtent } from './DayChart';
import { LineOverview } from './LineOverview';
import './bus.css';
import { LineSelect } from '../../shared/lineselect';

// A line's brigades through a day (?line=134&date=2026-12-06), or one bus through it (?vehicle=1710&date=…; date: a
// service day, by default today). The chosen line and brigade stay when the date changes, whichever bus ran it then.
// The live page's trip panel links here for the bus it shows.

const today = () => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Warsaw' }).format(new Date());

const dayBefore = (day: string) => {
  const [y, m, d] = day.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d - 1)).toISOString().slice(0, 10);
};

const mean = (xs: number[]) => (xs.length ? xs.reduce((a, b) => a + b, 0) / xs.length : null);

/** a trip of the day with its numbers for the table; i: its place in the day (the chart's strip) */
interface TripRow { i: number; trip: DayTrip; from: string; to: string; start: number; end: number; mean: number; max: number }

const tripRow = (trip: DayTrip, i: number): TripRow => {
  const d = trip.stops.map(s => s.delay_min);
  return {
    i, trip, from: trip.stops[0].actual.slice(0, 5), to: trip.stops[trip.stops.length - 1].actual.slice(0, 5),
    start: d[0], end: d[d.length - 1], mean: mean(d)!, max: Math.max(...d),
  };
};

const TRIP_COLS: Col<TripRow>[] = [
  { id: 'n', label: '#', num: true, value: r => r.i + 1 },
  { id: 'line', label: t.common.line, value: r => r.trip.line, cell: r => <span class="line-badge">{r.trip.line}</span> },
  { id: 'dir', label: t.common.direction, value: r => r.trip.direction },
  { id: 'brig', label: t.common.brigadeShort, value: r => r.trip.brigade },
  { id: 'from', label: t.bus.colFrom, value: r => r.from },
  { id: 'to', label: t.bus.colTo, value: r => r.to },
  { id: 'stops', label: t.bus.colStops, num: true, value: r => r.trip.stops.length },
  { id: 'start', label: t.bus.colStart, num: true, value: r => r.start, cell: r => <DelayPill d={r.start} /> },
  { id: 'end', label: t.bus.colEnd, num: true, value: r => r.end, cell: r => <DelayPill d={r.end} /> },
  { id: 'mean', label: t.bus.colMean, num: true, value: r => r.mean, cell: r => <DelayPill d={Math.round(r.mean * 10) / 10} /> },
  { id: 'max', label: t.bus.colMax, num: true, value: r => r.max, cell: r => <DelayPill d={r.max} /> },
  ...(isDev ? [{ id: 'trip', label: t.common.trip, value: (r: TripRow) => r.trip.trip_id, cls: 'muted',
    cell: (r: TripRow) => <span title={r.trip.trip_id}>{shortTrip(r.trip.trip_id)}</span> }] : []),
];

function App() {
  const params = new URLSearchParams(location.search);
  const [vehicle, setVehicle] = useState(params.get('vehicle') ?? '');
  const [line, setLine] = useState(params.get('line') ?? '');
  /** the chosen brigade of the line; '': all of them. The vehicle is the one that ran it on the shown day */
  const [brigade, setBrigade] = useState('');
  const [lineDay, setLineDay] = useState<LineDay | null>(null);
  const [date, setDate] = useState(params.get('date') || today());
  const [day, setDay] = useState<VehicleDay | null>(null);
  const [vehicles, setVehicles] = useState<DayVehicles | null>(null);
  const [active, setActive] = useState<number | null>(null);
  /** the time the chart is narrowed to (minutes since the day's midnight); null: the whole day */
  const [range, setRange] = useState<[number, number] | null>(null);
  const [err, setErr] = useState('');
  const kept = useRetention();

  const loadDay = () => {
    if (!vehicle) { setDay(null); return; }
    getJson<VehicleDay>(`/api/vehicle/${encodeURIComponent(vehicle)}/day?` + query({ date }))
      .then(d => { setDay(d); setErr(''); }).catch(e => setErr(t.common.loadError(e)));
  };
  useEffect(() => {
    setRange(null);
    loadDay();
  }, [vehicle, date]);
  useEffect(() => {
    history.replaceState(null, '', '?' + query({ line: vehicle ? '' : line, vehicle, date: date === today() ? '' : date }));
  }, [line, vehicle, date]);
  const loadLine = () => {
    if (!line || vehicle) return;
    getJson<LineDay>(`/api/line/${encodeURIComponent(line)}/day?` + query({ date }))
      .then(d => { setLineDay(d); setErr(''); }).catch(e => setErr(t.common.loadError(e)));
  };
  useEffect(loadLine, [line, vehicle, date]);
  const loadVehicles = () => {
    getJson<DayVehicles>('/api/vehicles?' + query({ date })).then(setVehicles).catch(() => setVehicles(null));
  };
  useEffect(loadVehicles, [date]);
  const runs = vehicles?.vehicles ?? [];
  const lines = [...new Set(runs.map(r => r.line))];
  const ofLine = runs.filter(r => r.line === line);
  const chosen = ofLine.find(r => r.vehicle === vehicle && r.brigade === brigade);
  // once the day's list is here: a vehicle from the link says its line and brigade, and a brigade says its vehicle
  useEffect(() => {
    if (vehicles?.date !== date) return;
    if (vehicle && !brigade) {
      const r = runs.find(r => r.vehicle === vehicle && (!line || r.line === line));
      if (r) { setLine(r.line); setBrigade(r.brigade); }
    } else if (!vehicle && brigade) {
      setVehicle(ofLine.find(r => r.brigade === brigade)?.vehicle ?? '');
    }
  }, [vehicles, vehicle, brigade]);
  const pickLine = (l: string) => { setLine(l); setBrigade(''); setVehicle(''); };
  const pickRun = (b: string, v: string) => { setBrigade(b); setVehicle(v); };
  // the vehicle goes, the line and brigade stay: another day, another bus may run them
  const pickDate = (d: string) => { setDate(d); setVehicle(''); };
  // the list of the chosen day, not the one still shown while the new day loads
  const listed = vehicles?.date === date;
  const noRuns = listed && !runs.length;
  const missing = listed && !!brigade && !ofLine.some(r => r.brigade === brigade);
  const overview = lineDay && lineDay.line === line && lineDay.date === date ? lineDay : null;
  const runKey = (r: DayRun) => `${r.brigade}/${r.vehicle}`;
  useInterval(() => { if (date === today()) { loadDay(); loadLine(); loadVehicles(); } }, 60000, true);   // a past day does not change

  const shown = day && day.vehicle === vehicle && day.date === date ? day : null;
  const rows = shown?.trips.map(tripRow) ?? [];
  const all = shown?.trips.flatMap(tr => tr.stops) ?? [];
  const judged = all.filter(s => s.hit != null);
  const [full0, full1] = shown ? dayExtent(shown.trips) : [0, 1];
  const [from, to] = range ?? [full0, full1];
  /** a time typed in an HH:MM box as minutes of the service day: a time before the day's start is after midnight */
  const parseTime = (v: string) => {
    const m = Number(v.slice(0, 2)) * 60 + Number(v.slice(3, 5));
    return m < full0 && m + 1440 <= full1 + 60 ? m + 1440 : m;
  };
  const setEdge = (edge: 0 | 1, v: string) => {
    if (!v) return;
    const m = parseTime(v);
    const [a, b] = edge === 0 ? [m, to] : [from, m];
    if (b - a >= 1) setRange(a <= full0 && b >= full1 ? null : [a, b]);
  };

  return (
    <>
      <Header page="bus" title={t.bus.title} />
      <StatusStrip>
        {kept && <StatusItem>{t.retention.history(kept.days)}</StatusItem>}
        {vehicles && <StatusItem>{t.bus.vehiclesOf(new Set(runs.map(r => r.vehicle)).size)}</StatusItem>}
        {shown && <StatusItem>{t.bus.trips(shown.trips.length)} · {t.bus.stops(all.length)}</StatusItem>}
        {date === today() && <StatusItem>{t.common.refreshedEvery(60)}</StatusItem>}
        {err && <StatusItem level="bad">{err}</StatusItem>}
      </StatusStrip>
      <main class="page-main bus-page">
        <div class="controls">
          <label>{t.bus.date}
            <input type="date" value={date} max={today()}
                   onChange={e => pickDate(e.currentTarget.value || today())} />
          </label>
          <LineSelect label={t.common.line} value={line} lines={lines} placeholder={t.bus.chooseLine} onPick={pickLine} />
          <label>{t.bus.bus}
            <select value={chosen ? runKey(chosen) : ''} disabled={!ofLine.length}
                    onChange={e => { const [b, v] = e.currentTarget.value.split('/'); pickRun(b ?? '', v ?? ''); }}>
              <option value="">{ofLine.length ? t.bus.allBrigades(ofLine.length) : ''}</option>
              {ofLine.map(r => <option key={runKey(r)} value={runKey(r)}>{t.bus.runLabel(r.brigade, r.from, r.to, r.vehicle)}</option>)}
            </select>
          </label>
        </div>

        {noRuns && !vehicle ? (
          <div class="bus-empty" role="status">
            <b>{t.bus.noRuns(date === today() ? '' : date)}</b>
            <p>{t.bus.otherDate}</p>
            <button type="button" onClick={() => pickDate(dayBefore(date))}>{t.bus.previousDay}</button>
          </div>
        ) : !vehicle && !line ? <p class="muted">{t.bus.pick}</p>
          : !vehicle && brigade && !missing ? (!err && <p class="muted">{t.common.loading}</p>)
          : !vehicle ? (!overview ? (!err && <p class="muted">{t.common.loading}</p>) : (
            <>
              {missing && <p class="bus-missing" role="status">{t.bus.brigadeMissing(brigade)}</p>}
              {!overview.runs.length ? <p class="muted">{t.bus.noLineRuns}</p> : (
                <Section title={t.bus.overviewTitle} sub={t.bus.overviewSub}>
                  <LineOverview day={overview} onPick={r => pickRun(r.brigade, r.vehicle)} />
                </Section>
              )}
            </>
          ))
          : !shown ? (!err && <p class="muted">{t.common.loading}</p>)
          : !shown.trips.length ? <p class="muted">{t.bus.noTrips}</p>
          : (
            <>
              <Section title={t.bus.chartTitle} sub={t.bus.chartSub}>
                <Stats>
                  <Stat label={t.bus.statTrips} value={shown.trips.length} />
                  <Stat label={t.bus.statMean} value={fmtDelay(mean(all.map(s => s.delay_min)))} />
                  <Stat label={t.bus.statMax} value={fmtDelay(Math.max(...all.map(s => s.delay_min)))} />
                  {judged.length > 0 && <Stat label={t.bus.statHit}
                    value={`${Math.round((100 * judged.filter(s => s.hit).length) / judged.length)}%`} />}
                </Stats>
                <div class="controls zoom">
                  <label>{t.bus.zoomFrom}
                    <input type="time" value={hm(Math.floor(from) % 1440)} onChange={e => setEdge(0, e.currentTarget.value)} />
                  </label>
                  <label>{t.bus.zoomTo}
                    <input type="time" value={hm(Math.ceil(to) % 1440)} onChange={e => setEdge(1, e.currentTarget.value)} />
                  </label>
                  <button type="button" disabled={!range} onClick={() => setRange(null)}>{t.bus.wholeDay}</button>
                </div>
                <DayChart trips={shown.trips} range={range} onRange={setRange} active={active} onActive={setActive} />
              </Section>
              <Section title={t.bus.tripsTitle}>
                <TableBox>
                  <DataTable cols={TRIP_COLS} rows={rows} rowKey={r => r.trip.trip_id + r.i}
                             onHover={r => setActive(r?.i ?? null)} isHovered={r => r.i === active}
                             onRow={r => setRange([Math.max(full0, Math.floor(r.trip.stops[0].t) - 5),
                                                   Math.min(full1, Math.ceil(r.trip.stops[r.trip.stops.length - 1].t) + 5)])}
                             rowTitle={() => t.bus.rowZoom} />
                </TableBox>
              </Section>
            </>
          )}
      </main>
    </>
  );
}

mount(<App />);
