import type { ComponentChildren } from 'preact';
import { useEffect, useState } from 'preact/hooks';
import { getJson, query } from '../../shared/api';
import { Header, Lamp as StripLamp, mount, Section, Share, StatusItem, StatusStrip, TableBox } from '../../shared/components';
import { ago, bytes, dhms, hms, num, shortTrip } from '../../shared/format';
import { useInterval, useMount } from '../../shared/hooks';
import { DataTable, type Col } from '../../shared/table';
import type { Diag, DiagVehicle, LogLine, PollRow, Storage } from '../../shared/types';
import './diagnostics.css';

type Light = 'ok' | 'warn' | 'bad';

/** the five health lights, used by the cards and the status strip */
function lights(d: Diag) {
  const p = d.poll, interval = p.expected_interval_s, tt = d.timetable;
  const online = d.vehicles.filter(v => v.presence === 'online').length;
  return {
    online,
    poll: (p.consecutive_failures > 0 ? 'bad' : p.last_poll_age_s == null ? 'warn'
      : p.last_poll_age_s > interval * 3 ? 'bad' : p.last_poll_age_s > interval * 1.5 ? 'warn' : 'ok') as Light,
    buses: (online ? 'ok' : 'warn') as Light,
    db: (d.db_error ? 'bad' : !d.db || d.db.last_fetched_age_s == null ? 'warn'
      : d.db.last_fetched_age_s > interval * 4 ? 'bad' : 'ok') as Light,
    timetable: (tt.trips > 0 && tt.has_today ? 'ok' : 'bad') as Light,
  };
}

const SECTIONS: [string, string][] = [
  ['stan', 'stan'], ['baza', 'baza'], ['autobusy', 'autobusy'], ['milczace', 'milczące brygady'], ['odpytania', 'odpytania'], ['logi', 'logi'],
];

function App() {
  const [d, setD] = useState<Diag | null>(null);
  const [err, setErr] = useState('');
  const [auto, setAuto] = useState(true);

  const load = () => getJson<Diag>('/api/diag').then(x => { setD(x); setErr(''); })
    .catch(e => setErr('nie można pobrać diagnostyki (czy aplikacja działa?): ' + e));
  useMount(load);
  useInterval(() => { if (auto) load(); }, 5000, true);
  const l = d && lights(d);

  return (
    <>
      <Header page="diagnostics" title="Diagnostyka" />
      <StatusStrip>
        {l && <>
          <StripLamp level={l.poll}>API</StripLamp>
          <StripLamp level={l.buses}>autobusy {l.online}</StripLamp>
          <StripLamp level={l.db}>baza</StripLamp>
          <StripLamp level={l.timetable}>rozkład</StripLamp>
        </>}
        {err && <StatusItem level="bad">{err}</StatusItem>}
        <span class="spacer" />
        {d && <StatusItem>odświeżono {hms(d.now)}</StatusItem>}
        <StatusItem><label><input type="checkbox" checked={auto} onChange={e => setAuto(e.currentTarget.checked)} /> odświeżaj co 5 s</label></StatusItem>
      </StatusStrip>
      <nav class="jump-nav">{SECTIONS.map(([id, label]) => <a key={id} href={'#' + id}>{label}</a>)}</nav>
      <main class="page-main">
        {d && l && <>
          <Section id="stan" title="Stan"><Cards d={d} l={l} /></Section>
          <StorageSection d={d} />
          <Vehicles list={d.vehicles} />
          <Silent d={d} />
          <Polls d={d} />
        </>}
        <Logs refreshKey={d?.now} />
      </main>
    </>
  );
}

const Lamp = ({ light }: { light: Light }) => <span class={'light ' + light} />;
const Row = ({ k, children }: { k: string; children: ComponentChildren }) => <><dt>{k}</dt><dd>{children}</dd></>;
const Ago = ({ iso, s }: { iso: string | null; s: number | null }) => <>{hms(iso)} <span class="muted">({ago(s)} temu)</span></>;

function Card({ light, title, children }: { light: Light; title: string; children: ComponentChildren }) {
  return <div class={'card ' + light}><h3><Lamp light={light} /> {title}</h3><dl>{children}</dl></div>;
}

function Cards({ d, l }: { d: Diag; l: ReturnType<typeof lights> }) {
  const p = d.poll, c = d.config, tt = d.timetable;
  const days = d.db?.timetable_days ?? [];
  return (
    <div class="cards">
      <Card light={l.poll} title="Odpytywanie API">
        <Row k="ostatnie odpytanie"><Ago iso={p.last_poll} s={p.last_poll_age_s} /></Row>
        <Row k="ostatni sukces"><Ago iso={p.last_success} s={p.last_success_age_s} /></Row>
        <Row k="porażki z rzędu">{p.consecutive_failures ? <span class="bad">{p.consecutive_failures}</span> : '0'}</Row>
        <Row k="ostatni błąd">{p.last_error ? <span class="bad">{p.last_error}</span> : '–'}</Row>
      </Card>
      <Card light={l.buses} title="Autobusy">
        <Row k="online teraz">{l.online} z {d.vehicles.length} widzianych</Row>
        <Row k="linie">{c.lines.join(', ')}</Row>
        <Row k="co ile odpytujemy">{c.poll_interval_s} s</Row>
        <Row k="godziny zbierania">{c.collection_hours.length ? c.collection_hours.join(', ') : 'całą dobę'}</Row>
      </Card>
      <Card light={l.db} title="Baza danych">
        {d.db_error || !d.db ? <Row k="błąd"><span class="bad">{d.db_error}</span></Row> : <>
          <Row k="ostatni zapis pozycji"><Ago iso={d.db.last_fetched_at} s={d.db.last_fetched_age_s} /></Row>
          <Row k="pozycji w ost. godzinie">{d.db.positions_last_hour}</Row>
          <Row k="pojazdów w ost. 10 min">{d.db.vehicles_last_ten_min}</Row>
          <Row k="przejść przez przystanki dziś">{d.db.passages_today}</Row>
          {d.db.storage && <Row k="rozmiar bazy">{bytes(d.db.storage.database_bytes)}</Row>}
        </>}
      </Card>
      <Card light={l.timetable} title="Rozkład">
        <Row k="załadowany dzień">{tt.day ?? '–'}</Row>
        <Row k="kursów w pamięci">{tt.trips}</Row>
        <Row k="dni w pamięci">{tt.service_dates.map(x => x.slice(5)).join(', ') || '–'}</Row>
        {!tt.has_today && <Row k="uwaga"><span class="bad">brak kursów na dziś: rozkład jest nieaktualny lub dla złego dnia</span></Row>}
        <Row k="załadowany o">{dhms(tt.loaded_at)}</Row>
        {d.db && <Row k="zapisane dni w bazie">{days.length
          ? `${days[0].slice(5)} … ${days[days.length - 1].slice(5)} (${days.length})` : <span class="bad">brak</span>}</Row>}
      </Card>
      <Card light="ok" title="Aplikacja">
        <Row k="działa od">{dhms(d.started_at)} <span class="muted">({ago(d.uptime_s)})</span></Row>
        <Row k="pamięć JVM">{d.jvm.used_mb} / {d.jvm.max_mb} MB</Row>
        <Row k="wątki">{d.jvm.threads}</Row>
        <Row k="wersja dopasowania">{c.matcher_version}</Row>
      </Card>
    </div>
  );
}

type TableRow = Storage['tables'][number];
type DayRow = Storage['positions_per_day'][number];

function StorageSection({ d }: { d: Diag }) {
  const s: Storage | null | undefined = d.db?.storage;
  const top = s ? Math.max(1, ...s.positions_per_day.map(x => x.positions)) : 1;
  const tableCols: Col<TableRow>[] = [
    { id: 'name', label: 'Tabela', value: t => t.name },
    { id: 'rows', label: 'Wierszy (~)', title: 'oszacowanie planera zapytań, może się spóźniać', num: true, value: t => t.rows, cell: t => num(t.rows) },
    { id: 'data', label: 'Dane', num: true, value: t => t.data_bytes, cell: t => bytes(t.data_bytes) },
    { id: 'total', label: 'Z indeksami', num: true, value: t => t.total_bytes, cell: t => bytes(t.total_bytes) },
    { id: 'share', label: 'Udział w bazie', value: t => t.total_bytes, cell: t => <Share share={t.total_bytes / Math.max(1, s!.database_bytes)} /> },
  ];
  const dayCols: Col<DayRow>[] = [
    { id: 'day', label: 'Dzień', value: x => x.day },
    { id: 'n', label: 'Pozycji', num: true, value: x => x.positions, cell: x => num(x.positions) },
    { id: 'bar', label: '', cell: x => <Share share={x.positions / top} /> },
  ];
  const sub = s ? `baza ${bytes(s.database_bytes)}` + (s.span_days != null ? ` · dane z ${s.span_days} d` : '')
    + (s.growth_bytes_per_day != null ? ` · przybywa ok. ${bytes(s.growth_bytes_per_day)}/dobę` : ' · za mało danych na tempo przyrostu') : undefined;
  return (
    <Section id="baza" title="Zapełnienie bazy" sub={sub}>
      {!s ? <p class="muted">{d.db_error ? 'baza niedostępna' : 'brak danych'}</p> : (
        <div class="two-col">
          <TableBox><DataTable cols={tableCols} rows={s.tables} rowKey={t => t.name} /></TableBox>
          <div>
            <div class="muted box-caption">pozycje GPS według dnia (czas Warszawy), najnowsze u góry</div>
            <TableBox><DataTable cols={dayCols} rows={s.positions_per_day} rowKey={x => x.day} empty="brak pozycji z ostatnich dni" /></TableBox>
          </div>
        </div>
      )}
    </Section>
  );
}

const PRESENCE = { online: 'online', stale_gps: 'stary GPS', missing: 'brak w API' } as const;
const PRESENCE_ORDER = { missing: 0, stale_gps: 1, online: 2 } as const;
const isProblem = (v: DiagVehicle) => v.presence !== 'online' || v.match_status === 'unmatched' || v.rt_agrees === false;

const VEHICLE_COLS: Col<DiagVehicle>[] = [
  { id: 'veh', label: 'Pojazd', value: v => v.vehicle },
  { id: 'line', label: 'Linia', value: v => v.line, cls: 'strong' },
  { id: 'brig', label: 'Brygada', value: v => v.brigade },
  { id: 'api', label: 'API', value: v => PRESENCE_ORDER[v.presence], cell: v => <span class={'badge ' + v.presence}>{PRESENCE[v.presence]}</span> },
  { id: 'gps', label: 'GPS sprzed', num: true, value: v => v.gps_age_s, cell: v => <span class={v.gps_age_s > 120 ? 'bad' : ''}>{ago(v.gps_age_s)}</span> },
  { id: 'seen', label: 'Widziany sprzed', num: true, value: v => v.seen_age_s, cell: v => ago(v.seen_age_s) },
  { id: 'match', label: 'Dopasowanie', value: v => v.match_status, cell: v => v.match_status ?? '–' },
  { id: 'dir', label: 'Kierunek kursu', value: v => v.headsign, cell: v => v.headsign ?? '' },
  { id: 'delay', label: 'Opóźn.', num: true, value: v => v.delay_min,
    cell: v => (v.delay_min == null ? '' : (v.delay_min > 0 ? '+' : '') + v.delay_min) },
  { id: 'rt', label: 'RT', title: 'czy GTFS-RT zgadza się z naszym kursem', value: v => (v.rt_agrees == null ? 2 : v.rt_agrees ? 0 : 1),
    cell: v => (v.rt_agrees == null ? <span class="muted">–</span> : v.rt_agrees ? <span class="good">✓</span> : <span class="bad">✗</span>) },
  { id: 'reason', label: 'Powód', value: v => v.reason, cls: 'wrap muted', cell: v => v.reason ?? '' },
];

function Vehicles({ list: all }: { list: DiagVehicle[] }) {
  const [filter, setFilter] = useState('problem');
  const list = all.filter(v => filter === 'all' || (filter === 'online' ? v.presence === 'online' : isProblem(v)));
  const count = (k: DiagVehicle['presence']) => all.filter(v => v.presence === k).length;
  return (
    <Section id="autobusy" title="Autobusy" sub={`online ${count('online')} · stary GPS ${count('stale_gps')} · brak w API ${count('missing')}`}
             tools={<label>pokaż <select value={filter} onChange={e => setFilter(e.currentTarget.value)}>
               <option value="all">wszystkie od startu aplikacji ({all.length})</option>
               <option value="online">tylko online ({count('online')})</option>
               <option value="problem">tylko z problemem ({all.filter(isProblem).length})</option>
             </select></label>}>
      <TableBox tall>
        <DataTable cols={VEHICLE_COLS} rows={list} rowKey={v => v.vehicle}
                   empty={all.length ? 'nic do pokazania przy tym filtrze' : 'API jeszcze nie zwróciło żadnego pojazdu'} />
      </TableBox>
    </Section>
  );
}

type SilentRow = Diag['silent'][number];
const SILENT_COLS: Col<SilentRow>[] = [
  { id: 'line', label: 'Linia', value: s => s.line, cls: 'strong' },
  { id: 'brig', label: 'Brygada', value: s => s.brigade },
  { id: 'trip', label: 'Kurs', value: s => s.trip_id, cls: 'muted', cell: s => shortTrip(s.trip_id) },
  { id: 'dir', label: 'Kierunek', value: s => s.headsign },
  { id: 'from', label: 'Od', value: s => s.from },
  { id: 'to', label: 'Do', value: s => s.to },
  { id: 'veh', label: 'Ostatni pojazd', value: s => s.last_vehicle, cell: s => s.last_vehicle ?? <span class="muted">nigdy nie widziany</span> },
  { id: 'seen', label: 'Widziany sprzed', num: true, value: s => s.last_seen_age_s, cell: s => ago(s.last_seen_age_s) },
];

function Silent({ d }: { d: Diag }) {
  return (
    <Section id="milczace" title="Kursy, które powinny jechać, a brygada milczy" sub="wg rozkładu, bez pojazdu w ostatnim odpytaniu">
      <TableBox>
        <DataTable cols={SILENT_COLS} rows={d.silent} rowKey={s => s.trip_id} empty="każdy kurs w trakcie ma pojazd w ostatnim odpytaniu" />
      </TableBox>
    </Section>
  );
}

const POLL_COLS: Col<PollRow>[] = [
  { id: 'at', label: 'Czas', value: r => r.at, cell: r => hms(r.at) },
  { id: 'ok', label: 'Wynik', value: r => (r.ok ? 1 : 0), cell: r => (r.ok ? <span class="good">ok</span> : <span class="bad">błąd</span>) },
  { id: 'fetched', label: 'Z API', title: 'odczyty zwrócone przez API', num: true, value: r => r.fetched },
  { id: 'stored', label: 'Zapisane', title: 'zapisane (bez duplikatów)', num: true, value: r => r.stored },
  { id: 'dup', label: 'Duplikaty', num: true, value: r => r.duplicates },
  { id: 'stale', label: 'Stare', num: true, value: r => r.stale },
  { id: 'jumps', label: 'Skoki GPS', num: true, value: r => r.gps_jumps },
  { id: 'matched', label: 'Dopasowane', num: true, value: r => r.matched },
  { id: 'unmatched', label: 'Niedop.', num: true, value: r => r.unmatched },
  { id: 'rt', label: 'GTFS-RT', num: true, value: r => r.rt_vehicles },
  { id: 'ms', label: 'Czas', num: true, value: r => r.ms, cell: r => `${r.ms} ms` },
  { id: 'err', label: 'Błąd', value: r => r.error, cls: 'wrap bad', cell: r => r.error ?? '' },
];

function Polls({ d }: { d: Diag }) {
  return (
    <Section id="odpytania" title="Ostatnie odpytania" sub="najnowsze u góry">
      <TableBox>
        <DataTable cols={POLL_COLS} rows={d.poll.recent} rowKey={r => r.at} rowClass={r => (r.ok ? '' : 'failed')}
                   empty="jeszcze żadnego odpytania od startu" />
      </TableBox>
    </Section>
  );
}

/** The app's recent log lines; reloaded with each diagnostics refresh (refreshKey) and when the filter changes. */
function Logs({ refreshKey }: { refreshKey?: string }) {
  const [level, setLevel] = useState('INFO');
  const [grep, setGrep] = useState('');
  const [lines, setLines] = useState<LogLine[]>([]);
  useEffect(() => {
    getJson<LogLine[]>('/api/diag/logs?' + query({ level, limit: 300 })).then(setLines).catch(() => { /* keep the last lines */ });
  }, [level, refreshKey]);
  const q = grep.trim().toLowerCase();
  const shown = lines.filter(l => !q || (l.message + l.logger).toLowerCase().includes(q));
  return (
    <Section id="logi" title="Logi aplikacji" sub="ostatnie linie z pamięci (po restarcie puste)"
             tools={<>
               <label>poziom <select value={level} onChange={e => setLevel(e.currentTarget.value)}>
                 {['ERROR', 'WARN', 'INFO', 'DEBUG'].map(l => <option key={l}>{l}</option>)}
               </select></label>
               <label>szukaj <input placeholder="tekst" value={grep} onInput={e => setGrep(e.currentTarget.value)} /></label>
               <span class="muted">{shown.length} linii</span>
             </>}>
      <div class="logs">
        {shown.length ? shown.map((l, i) => <div key={i} class={l.level}>{hms(l.at)} {l.level.padEnd(5)} {l.logger}: {l.message}</div>)
          : <div class="muted">brak linii o tym poziomie</div>}
      </div>
    </Section>
  );
}

mount(<App />);
