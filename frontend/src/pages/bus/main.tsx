import { useEffect, useState } from 'preact/hooks';
import { getJson, query } from '../../shared/api';
import { DelayPill, Header, mount, Section, Stat, Stats, StatusItem, StatusStrip, TableBox } from '../../shared/components';
import { fmtDelay, shortTrip } from '../../shared/format';
import { t } from '../../shared/i18n';
import { useInterval } from '../../shared/hooks';
import { DataTable, type Col } from '../../shared/table';
import type { DayTrip, DayVehicles, VehicleDay } from '../../shared/types';
import { DayChart } from './DayChart';
import './bus.css';

// One bus through its whole day: ?vehicle=1710&date=2026-12-06 (date: a service day, by default today).
// The live page's trip panel links here for the bus it shows.

const today = () => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Warsaw' }).format(new Date());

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
  { id: 'trip', label: t.common.trip, value: r => r.trip.trip_id, cls: 'muted', cell: r => <span title={r.trip.trip_id}>{shortTrip(r.trip.trip_id)}</span> },
];

function App() {
  const params = new URLSearchParams(location.search);
  const [vehicle, setVehicle] = useState(params.get('vehicle') ?? '');
  const [date, setDate] = useState(params.get('date') || today());
  const [typed, setTyped] = useState(vehicle);
  const [day, setDay] = useState<VehicleDay | null>(null);
  const [vehicles, setVehicles] = useState<DayVehicles | null>(null);
  const [active, setActive] = useState<number | null>(null);
  const [err, setErr] = useState('');

  const loadDay = () => {
    if (!vehicle) { setDay(null); return; }
    getJson<VehicleDay>(`/api/vehicle/${encodeURIComponent(vehicle)}/day?` + query({ date }))
      .then(d => { setDay(d); setErr(''); }).catch(e => setErr(t.common.loadError(e)));
  };
  useEffect(() => {
    history.replaceState(null, '', '?' + query({ vehicle, date: date === today() ? '' : date }));
    loadDay();
  }, [vehicle, date]);
  useEffect(() => {
    getJson<DayVehicles>('/api/vehicles?' + query({ date })).then(setVehicles).catch(() => setVehicles(null));
  }, [date]);
  useInterval(() => { if (date === today()) loadDay(); }, 60000, true);   // a past day does not change

  const shown = day && day.vehicle === vehicle && day.date === date ? day : null;
  const rows = shown?.trips.map(tripRow) ?? [];
  const all = shown?.trips.flatMap(tr => tr.stops) ?? [];
  const judged = all.filter(s => s.hit != null);
  const lines = vehicles?.vehicles.find(v => v.vehicle === vehicle)?.lines;

  return (
    <>
      <Header page="bus" title={t.bus.title} />
      <StatusStrip>
        {vehicles && <StatusItem>{t.bus.vehiclesOf(vehicles.vehicles.length)}</StatusItem>}
        {shown && <StatusItem>{t.bus.trips(shown.trips.length)} · {t.bus.stops(all.length)}</StatusItem>}
        {date === today() && <StatusItem>{t.common.refreshedEvery(60)}</StatusItem>}
        {err && <StatusItem level="bad">{err}</StatusItem>}
      </StatusStrip>
      <main class="page-main bus-page">
        <form class="controls" onSubmit={e => { e.preventDefault(); setVehicle(typed.trim()); }}>
          <label>{t.bus.vehicle}
            <input list="bus-vehicles" value={typed} size={10} inputMode="numeric"
                   onInput={e => setTyped(e.currentTarget.value)}
                   onChange={e => setVehicle(e.currentTarget.value.trim())} />
            <datalist id="bus-vehicles">
              {vehicles?.vehicles.map(v => <option key={v.vehicle} value={v.vehicle}>{v.lines.join(', ')}</option>)}
            </datalist>
          </label>
          <label>{t.bus.date}
            <input type="date" value={date} max={today()} onChange={e => setDate(e.currentTarget.value || today())} />
          </label>
          <button type="submit">{t.bus.show}</button>
          {lines && <span class="muted bus-lines">{t.common.line}: {lines.join(', ')}</span>}
        </form>

        {!vehicle ? <p class="muted">{t.bus.pick}</p>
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
                <DayChart trips={shown.trips} active={active} onActive={setActive} />
              </Section>
              <Section title={t.bus.tripsTitle}>
                <TableBox>
                  <DataTable cols={TRIP_COLS} rows={rows} rowKey={r => r.trip.trip_id + r.i}
                             onHover={r => setActive(r?.i ?? null)} isHovered={r => r.i === active} />
                </TableBox>
              </Section>
            </>
          )}
      </main>
    </>
  );
}

mount(<App />);
