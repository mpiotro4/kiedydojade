import { useEffect, useState } from 'preact/hooks';
import { getJson, query } from '../../shared/api';
import { EmptyRow, Header, mount } from '../../shared/components';
import { hm } from '../../shared/format';
import { useInterval, useMount } from '../../shared/hooks';
import type { ParkingChart, ParkingLot } from '../../shared/types';
import { Chart } from './Chart';
import './parking.css';

const DAYS = ['poniedziałek', 'wtorek', 'środa', 'czwartek', 'piątek', 'sobota', 'niedziela'];
const isoWeekday = (d: Date) => (d.getDay() + 6) % 7 + 1;

/** how full a lot is, 0–100, and its colour (null: capacity unknown) */
function fill(l: ParkingLot): [number, string] | null {
  if (!l.capacity) return null;
  const p = Math.max(0, Math.min(100, 100 * (1 - l.free / l.capacity)));
  return [p, p < 70 ? 'var(--ok)' : p < 90 ? 'var(--d1)' : 'var(--d6)'];
}

function App() {
  const [lots, setLots] = useState<ParkingLot[] | null>(null);
  const [sel, setSel] = useState<string | null>(null);
  const [weekday, setWeekday] = useState(isoWeekday(new Date()));
  const [date, setDate] = useState('');
  const [time, setTime] = useState('08:00');
  const [chart, setChart] = useState<ParkingChart | null>(null);
  const [err, setErr] = useState('');

  const loadLots = () => getJson<ParkingLot[]>('/api/parking').then(l => {
    setErr(''); setLots(l);
    setSel(s => s ?? l[0]?.id ?? null);               // the first lot until one is chosen
  }).catch(e => setErr('nie można pobrać danych: ' + e));

  const loadChart = () => {
    if (!sel) return;
    getJson<ParkingChart>('/api/parking/chart?' + query({ lot: sel, weekday, date }))
      .then(setChart).catch(e => setErr('wykres: ' + e.message));
  };

  useMount(loadLots);
  useEffect(loadChart, [sel, weekday, date]);
  useInterval(() => {
    loadLots();
    if (!date || date === new Date().toISOString().slice(0, 10)) loadChart();   // a past day does not change
  }, 60000, true);

  const pickDate = (v: string) => {
    setDate(v);
    if (v) setWeekday(isoWeekday(new Date(v + 'T12:00')));
  };

  return (
    <>
      <Header page="parking" title="Miejsca parkingowe" />
      <main>
        {err && <div class="err">{err}</div>}
        <table class="lots">
          <thead><tr><th>Parking</th><th>Wolne miejsca</th><th>Zapełnienie</th><th>Pojemność</th><th>Odczyt</th></tr></thead>
          <tbody>
            {lots && !lots.length && <EmptyRow cols={5}>Brak danych – kolektor jeszcze nic nie zapisał (sprawdź log aplikacji).</EmptyRow>}
            {lots?.map(l => {
              const f = fill(l);
              return (
                <tr key={l.id} class={sel === l.id ? 'sel' : ''} onClick={() => setSel(l.id)}>
                  <td>{l.name}</td>
                  <td class="free" style={{ color: f?.[1] ?? 'var(--unk)' }}>{l.free}</td>
                  <td>{f && <><span class="bar"><i style={{ width: f[0] + '%', background: f[1] }} /></span> <span class="muted">{Math.round(f[0])}%</span></>}</td>
                  <td class="muted">{l.capacity ?? '–'}</td>
                  <td class={l.stale ? '' : 'muted'}>{l.at}{l.stale ? ' (nieaktualne)' : ''}</td>
                </tr>
              );
            })}
          </tbody>
        </table>

        <h2>{chart ? `${chart.name} – ${chart.weekday_name}` : 'Wybierz parking'}</h2>
        <div class="controls">
          <label>Dzień tygodnia
            <select value={weekday} onChange={e => { setDate(''); setWeekday(+e.currentTarget.value); }}>
              {DAYS.map((d, i) => <option key={d} value={i + 1}>{d}</option>)}
            </select>
          </label>
          <label>Konkretna data (rzeczywisty przebieg)
            <input type="date" value={date} onChange={e => pickDate(e.currentTarget.value)} />
          </label>
          <label>Godzina (prognoza)
            <input type="time" value={time} onChange={e => setTime(e.currentTarget.value)} />
          </label>
        </div>
        {chart && <ForecastLine chart={chart} time={time} />}
        {chart && <Chart chart={chart} time={time} onHover={m => setTime(hm(Math.floor(m / 15) * 15))} />}
        <div class="legend chart-legend">
          <span><i style={{ background: 'var(--link)' }} />typowo (średnia z dni, ta pora)</span>
          <span><i style={{ background: 'var(--link)', opacity: 0.3, height: '10px' }} />zakres 10–90 percentyla</span>
          <span><i style={{ background: 'var(--d3)' }} />wybrana data (rzeczywiste)</span>
        </div>
        <div class="help">
          Dane o wolnych miejscach pobieramy z API Warszawy co 2 minuty i zapisujemy w bazie. Prognoza na dany dzień tygodnia i godzinę
          to średnia z zapisanych dni tygodnia o tej samej porze (kubełki co 15 min); pasmo pokazuje, jak bardzo wartości się wahały.
          Im więcej zebranych tygodni, tym wiarygodniejszy wykres
          {chart && ` – na razie ${chart.days} ${chart.days === 1 ? 'zapisany dzień' : 'zapisanych dni'} tego dnia tygodnia.`}
        </div>
      </main>
    </>
  );
}

/** the typical number of free spaces at the chosen time */
function ForecastLine({ chart, time }: { chart: ParkingChart; time: string }) {
  const [h, m] = (time || '08:00').split(':').map(Number), t = h * 60 + m;
  const p = chart.profile.find(p => t >= p.minute && t < p.minute + chart.bucket_min);
  return (
    <div class="forecast">
      {p ? <>
        <b>{chart.weekday_name} {hm(t)}</b>: typowo ok. <b class="big">{Math.round(p.avg)}</b> wolnych miejsc{' '}
        <span class="muted">(zakres {Math.round(p.p10)}–{Math.round(p.p90)}, z {p.samples} odczytów)</span>
      </> : <span class="muted">Brak zapisanych danych dla tej pory – kolektor jeszcze ich nie zebrał.</span>}
    </div>
  );
}

mount(<App />);
