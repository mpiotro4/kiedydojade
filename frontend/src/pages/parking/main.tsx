import { useEffect, useRef, useState } from 'preact/hooks';
import { getJson, query } from '../../shared/api';
import { Header, mount, Share, StatusItem, StatusStrip } from '../../shared/components';
import { hm } from '../../shared/format';
import { t } from '../../shared/i18n';
import { useInterval, useMount } from '../../shared/hooks';
import type { ParkingChart, ParkingLot } from '../../shared/types';
import { Chart } from './Chart';
import './parking.css';
import { TimeInput24 } from '../../shared/timeinput';

/** the weekday names in the page's language, Monday first (2024-01-01 was a Monday) */
const DAYS = Array.from({ length: 7 }, (_, i) => new Date(Date.UTC(2024, 0, 1 + i)).toLocaleDateString(t.locale, { weekday: 'long', timeZone: 'UTC' }));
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
  const [order, setOrder] = useState<Order>('name');

  const loadLots = () => getJson<ParkingLot[]>('/api/parking').then(l => {
    setErr(''); setLots(l);
    setSel(s => s ?? l[0]?.id ?? null);               // the first lot until one is chosen
  }).catch(e => setErr(t.common.loadError(e)));

  const loadChart = () => {
    if (!sel) return;
    getJson<ParkingChart>('/api/parking/chart?' + query({ lot: sel, weekday, date }))
      .then(setChart).catch(e => setErr(t.parking.chartError(e.message)));
  };

  useMount(loadLots);
  useEffect(loadChart, [sel, weekday, date]);
  useInterval(() => {
    loadLots();
    if (!date || date === new Date().toISOString().slice(0, 10)) loadChart();   // a past day does not change
  }, 60000, true);

  const day = useRef<HTMLElement>(null);
  const pickLot = (id: string) => {
    setSel(id);
    // narrow screens: the lot's day is below the list
    if (matchMedia('(max-width: 860px)').matches) day.current?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  };
  const pickDate = (v: string) => {
    setDate(v);
    if (v) setWeekday(isoWeekday(new Date(v + 'T12:00')));
  };

  const list = sortLots(lots ?? [], order);
  const stale = lots?.filter(l => l.stale).length ?? 0;
  const latest = lots?.reduce<string | null>((m, l) => (m == null || l.at > m ? l.at : m), null);
  const totalFree = lots?.reduce((n, l) => n + l.free, 0) ?? 0;

  return (
    <div class="park-page">
      <Header page="parking" title={t.parking.title} />
      <StatusStrip>
        {lots && <StatusItem>{t.parking.lots(lots.length)}</StatusItem>}
        {lots && <StatusItem>{t.parking.totalFree(totalFree)}</StatusItem>}
        {latest && <StatusItem>{t.parking.lastReading(latest)}</StatusItem>}
        {stale > 0 && <StatusItem level="warn">{t.parking.staleCount(stale)}</StatusItem>}
        <StatusItem>{t.common.refreshedEvery(60)}</StatusItem>
        {err && <StatusItem level="bad">{err}</StatusItem>}
      </StatusStrip>

      <div class="park-layout">
        <aside class="lots">
          <div class="lots-head">
            <span class="muted">{t.parking.sort}</span>
            <select value={order} onChange={e => setOrder(e.currentTarget.value as Order)}>
              <option value="name">{t.parking.byName}</option>
              <option value="free">{t.parking.byFree}</option>
              <option value="fill">{t.parking.byFill}</option>
            </select>
          </div>
          {lots && !lots.length && <p class="muted">{t.parking.noData}</p>}
          {list.map(l => <LotCard key={l.id} l={l} on={sel === l.id} onClick={() => pickLot(l.id)} />)}
        </aside>

        <main class="park-main" ref={day}>
          <div class="section-head">
            <h2>{chart ? `${chart.name} – ${DAYS[chart.weekday - 1]}` : t.parking.choose}</h2>
            {chart && <span class="section-sub">{t.parking.days(chart.days)}
              {chart.capacity ? t.parking.capacity(chart.capacity) : ''}</span>}
          </div>
          <div class="controls">
            <label>{t.parking.weekday}
              <select value={weekday} onChange={e => { setDate(''); setWeekday(+e.currentTarget.value); }}>
                {DAYS.map((d, i) => <option key={d} value={i + 1}>{d}</option>)}
              </select>
            </label>
            <label>{t.parking.date}
              <input type="date" value={date} onChange={e => pickDate(e.currentTarget.value)} />
            </label>
            <label>{t.parking.time}
              <TimeInput24 value={time} onChange={setTime} />
            </label>
          </div>
          {chart && <ForecastLine chart={chart} time={time} />}
          <div class="chart-box">
            {chart && <Chart chart={chart} time={time} onHover={m => setTime(hm(Math.floor(m / 15) * 15))} />}
            <div class="legend chart-legend">
              <span><i style={{ background: 'var(--link)' }} />{t.parking.typical}</span>
              <span><i style={{ background: 'var(--link)', opacity: 0.3, height: '10px' }} />{t.parking.band}</span>
              <span><i style={{ background: 'var(--d3)' }} />{t.parking.chosenDate}</span>
            </div>
          </div>
          <div class="help">{t.parking.help}</div>
        </main>
      </div>
    </div>
  );
}

type Order = 'name' | 'free' | 'fill';

const collator = new Intl.Collator(t.locale);
function sortLots(lots: ParkingLot[], order: Order) {
  const fillOf = (l: ParkingLot) => fill(l)?.[0] ?? -1;
  return [...lots].sort(order === 'free' ? (a, b) => b.free - a.free
    : order === 'fill' ? (a, b) => fillOf(b) - fillOf(a)
    : (a, b) => collator.compare(a.name, b.name));
}

/** one lot: free spaces large, how full as a bar, capacity and the reading's time */
function LotCard({ l, on, onClick }: { l: ParkingLot; on: boolean; onClick: () => void }) {
  const f = fill(l);
  return (
    <button class={'lot' + (on ? ' on' : '') + (l.stale ? ' stale' : '')} aria-pressed={on} onClick={onClick}>
      <span class="lot-name">{l.name}</span>
      <span class="lot-free" style={{ color: f?.[1] ?? 'var(--unk)' }}>{l.free}<small>{t.parking.free}</small></span>
      <span class="lot-meta">
        {f ? <><Share share={f[0] / 100} color={f[1]} /> {t.parking.fillOf(Math.round(f[0]), l.capacity)}</> : <span>{t.parking.capacityUnknown}</span>}
        <span class={l.stale ? 'warn' : ''}>{l.at}{l.stale ? t.parking.stale : ''}</span>
      </span>
    </button>
  );
}

/** the typical number of free spaces at the chosen time */
function ForecastLine({ chart, time }: { chart: ParkingChart; time: string }) {
  const T = t.parking;
  const [h, m] = (time || '08:00').split(':').map(Number), min = h * 60 + m;
  const p = chart.profile.find(p => min >= p.minute && min < p.minute + chart.bucket_min);
  return (
    <div class="forecast">
      {p ? <>
        <b>{DAYS[chart.weekday - 1]} {hm(min)}</b>{T.typicallyAbout}<b class="big">{Math.round(p.avg)}</b>{T.freeSpaces}{' '}
        <span class="muted">{T.range(Math.round(p.p10), Math.round(p.p90), p.samples)}</span>
      </> : <span class="muted">{T.noProfile}</span>}
    </div>
  );
}

mount(<App />);
