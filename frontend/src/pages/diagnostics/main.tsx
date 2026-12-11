import type { ComponentChildren } from 'preact';
import { useEffect, useState } from 'preact/hooks';
import { getJson, query } from '../../shared/api';
import { EmptyRow, Header, mount } from '../../shared/components';
import { ago, bytes, dhms, hms, num, shortTrip } from '../../shared/format';
import { useInterval, useMount } from '../../shared/hooks';
import type { Diag, DiagVehicle, LogLine, Storage } from '../../shared/types';
import './diagnostics.css';

type Light = 'ok' | 'warn' | 'bad';

function App() {
  const [d, setD] = useState<Diag | null>(null);
  const [err, setErr] = useState('');
  const [auto, setAuto] = useState(true);

  const load = () => getJson<Diag>('/api/diag').then(x => { setD(x); setErr(''); })
    .catch(e => setErr('nie można pobrać diagnostyki (czy aplikacja działa?): ' + e));
  useMount(load);
  useInterval(() => { if (auto) load(); }, 5000, true);

  return (
    <>
      <Header page="diagnostics" title="Diagnostyka">
        <span class="spacer" />
        <span class="muted">{d && 'odświeżono ' + hms(d.now)}</span>
        <label><input type="checkbox" checked={auto} onChange={e => setAuto(e.currentTarget.checked)} /> odświeżaj co 5 s</label>
      </Header>
      <main>
        {err && <div class="err">{err}</div>}
        {d && <>
          <Cards d={d} />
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
  return <div class="card"><h3><Lamp light={light} /> {title}</h3><dl>{children}</dl></div>;
}

function Cards({ d }: { d: Diag }) {
  const p = d.poll, interval = p.expected_interval_s, c = d.config, tt = d.timetable;
  const pollLight: Light = p.consecutive_failures > 0 ? 'bad' : p.last_poll_age_s == null ? 'warn'
    : p.last_poll_age_s > interval * 3 ? 'bad' : p.last_poll_age_s > interval * 1.5 ? 'warn' : 'ok';
  const online = d.vehicles.filter(v => v.presence === 'online').length;
  const dbLight: Light = d.db_error ? 'bad' : !d.db || d.db.last_fetched_age_s == null ? 'warn'
    : d.db.last_fetched_age_s > interval * 4 ? 'bad' : 'ok';
  const days = d.db?.timetable_days ?? [];
  return (
    <div class="cards">
      <Card light={pollLight} title="Odpytywanie API">
        <Row k="ostatnie odpytanie"><Ago iso={p.last_poll} s={p.last_poll_age_s} /></Row>
        <Row k="ostatni sukces"><Ago iso={p.last_success} s={p.last_success_age_s} /></Row>
        <Row k="porażki z rzędu">{p.consecutive_failures ? <span class="bad">{p.consecutive_failures}</span> : '0'}</Row>
        <Row k="ostatni błąd">{p.last_error ? <span class="bad">{p.last_error}</span> : '–'}</Row>
      </Card>
      <Card light={online ? 'ok' : 'warn'} title="Autobusy">
        <Row k="online teraz">{online} z {d.vehicles.length} widzianych</Row>
        <Row k="linie">{c.lines.join(', ')}</Row>
        <Row k="co ile odpytujemy">{c.poll_interval_s} s</Row>
        <Row k="godziny zbierania">{c.collection_hours.length ? c.collection_hours.join(', ') : 'całą dobę'}</Row>
      </Card>
      <Card light={dbLight} title="Baza danych">
        {d.db_error || !d.db ? <Row k="błąd"><span class="bad">{d.db_error}</span></Row> : <>
          <Row k="ostatni zapis pozycji"><Ago iso={d.db.last_fetched_at} s={d.db.last_fetched_age_s} /></Row>
          <Row k="pozycji w ost. godzinie">{d.db.positions_last_hour}</Row>
          <Row k="pojazdów w ost. 10 min">{d.db.vehicles_last_ten_min}</Row>
          <Row k="przejść przez przystanki dziś">{d.db.passages_today}</Row>
          {d.db.storage && <Row k="rozmiar bazy">{bytes(d.db.storage.database_bytes)}</Row>}
        </>}
      </Card>
      <Card light={tt.trips > 0 && tt.has_today ? 'ok' : 'bad'} title="Rozkład">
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

const Bar = ({ share }: { share: number }) => <div class="bar" style={{ width: Math.max(1, Math.round(100 * share)) + '%' }} />;

function StorageSection({ d }: { d: Diag }) {
  const s: Storage | null | undefined = d.db?.storage;
  const top = s ? Math.max(1, ...s.positions_per_day.map(x => x.positions)) : 1;
  return (
    <>
      <h2>Zapełnienie bazy <small>{s && `baza ${bytes(s.database_bytes)}`
        + (s.span_days != null ? ` · dane z ${s.span_days} d` : '')
        + (s.growth_bytes_per_day != null ? ` · przybywa ok. ${bytes(s.growth_bytes_per_day)}/dobę` : ' · za mało danych na tempo przyrostu')}</small></h2>
      <div class="scroll"><table>
        <thead><tr><th>Tabela</th><th title="oszacowanie planera zapytań, może się spóźniać">Wierszy (~)</th><th>Dane</th><th>Z indeksami</th><th style={{ minWidth: '160px' }}>Udział w bazie</th></tr></thead>
        <tbody>{!s ? <EmptyRow cols={5} cls="empty">{d.db_error ? 'baza niedostępna' : 'brak danych'}</EmptyRow>
          : s.tables.map(t => <tr key={t.name}><td>{t.name}</td><td>{num(t.rows)}</td><td>{bytes(t.data_bytes)}</td><td>{bytes(t.total_bytes)}</td>
              <td><Bar share={t.total_bytes / Math.max(1, s.database_bytes)} /></td></tr>)}</tbody>
      </table></div>
      <div class="tools" style={{ marginTop: '10px' }}><span class="muted">pozycje GPS według dnia (czas Warszawy), najnowsze u góry:</span></div>
      <div class="scroll"><table>
        <thead><tr><th>Dzień</th><th>Pozycji</th><th style={{ minWidth: '200px' }} /></tr></thead>
        <tbody>{s && (s.positions_per_day.length
          ? s.positions_per_day.map(x => <tr key={x.day}><td>{x.day}</td><td>{num(x.positions)}</td><td><Bar share={x.positions / top} /></td></tr>)
          : <EmptyRow cols={3} cls="empty">brak pozycji z ostatnich dni</EmptyRow>)}</tbody>
      </table></div>
    </>
  );
}

const PRESENCE = { online: 'online', stale_gps: 'stary GPS', missing: 'brak w API' } as const;
const isProblem = (v: DiagVehicle) => v.presence !== 'online' || v.match_status === 'unmatched' || v.rt_agrees === false;

function Vehicles({ list: all }: { list: DiagVehicle[] }) {
  const [filter, setFilter] = useState('problem');
  const list = all.filter(v => filter === 'all' || (filter === 'online' ? v.presence === 'online' : isProblem(v)));
  const count = (k: DiagVehicle['presence']) => all.filter(v => v.presence === k).length;
  return (
    <>
      <h2>Autobusy <small>online {count('online')} · stary GPS {count('stale_gps')} · brak w API {count('missing')}</small></h2>
      <div class="tools">
        <label>pokaż <select value={filter} onChange={e => setFilter(e.currentTarget.value)}>
          <option value="all">wszystkie od startu aplikacji</option>
          <option value="online">tylko online</option>
          <option value="problem">tylko z problemem (brak w API / stary GPS / niedopasowane)</option>
        </select></label>
      </div>
      <div class="scroll"><table>
        <thead><tr><th>Pojazd</th><th>Linia</th><th>Brygada</th><th>API</th><th>GPS sprzed</th><th>Widziany sprzed</th><th>Dopasowanie</th>
          <th>Kierunek kursu</th><th>Opóźn.</th><th title="czy GTFS-RT zgadza się z naszym kursem">RT</th><th>Powód</th></tr></thead>
        <tbody>{list.length ? list.map(v => (
          <tr key={v.vehicle}>
            <td>{v.vehicle}</td><td>{v.line}</td><td>{v.brigade}</td>
            <td><span class={'pill ' + v.presence}>{PRESENCE[v.presence]}</span></td>
            <td class={v.gps_age_s > 120 ? 'bad' : ''}>{ago(v.gps_age_s)}</td><td>{ago(v.seen_age_s)}</td>
            <td>{v.match_status ?? '–'}</td><td>{v.headsign ?? ''}</td>
            <td>{v.delay_min == null ? '' : (v.delay_min > 0 ? '+' : '') + v.delay_min}</td>
            <td>{v.rt_agrees == null ? <span class="muted">–</span> : v.rt_agrees ? '✓' : <span class="bad">✗</span>}</td>
            <td class="wrap muted">{v.reason ?? ''}</td>
          </tr>
        )) : <EmptyRow cols={11} cls="empty">{all.length ? 'nic do pokazania przy tym filtrze' : 'API jeszcze nie zwróciło żadnego pojazdu'}</EmptyRow>}</tbody>
      </table></div>
    </>
  );
}

function Silent({ d }: { d: Diag }) {
  return (
    <>
      <h2>Kursy, które powinny jechać, a brygada milczy <small>wg rozkładu, bez pojazdu w ostatnim odpytaniu</small></h2>
      <div class="scroll"><table>
        <thead><tr><th>Linia</th><th>Brygada</th><th>Kurs</th><th>Kierunek</th><th>Od</th><th>Do</th><th>Ostatni pojazd</th><th>Widziany sprzed</th></tr></thead>
        <tbody>{d.silent.length ? d.silent.map(s => (
          <tr key={s.trip_id}><td>{s.line}</td><td>{s.brigade}</td><td class="muted">{shortTrip(s.trip_id)}</td><td>{s.headsign}</td>
            <td>{s.from}</td><td>{s.to}</td><td>{s.last_vehicle ?? 'nigdy nie widziany'}</td><td>{ago(s.last_seen_age_s)}</td></tr>
        )) : <EmptyRow cols={8} cls="empty">każdy kurs w trakcie ma pojazd w ostatnim odpytaniu</EmptyRow>}</tbody>
      </table></div>
    </>
  );
}

function Polls({ d }: { d: Diag }) {
  return (
    <>
      <h2>Ostatnie odpytania <small>najnowsze u góry</small></h2>
      <div class="scroll"><table>
        <thead><tr><th>Czas</th><th>Wynik</th><th title="odczyty zwrócone przez API">Z API</th><th title="zapisane (bez duplikatów)">Zapisane</th><th>Duplikaty</th>
          <th>Stare</th><th>Skoki GPS</th><th>Dopasowane</th><th>Niedop.</th><th>GTFS-RT</th><th>Czas</th><th>Błąd</th></tr></thead>
        <tbody>{d.poll.recent.length ? d.poll.recent.map(r => (
          <tr key={r.at}><td>{hms(r.at)}</td><td>{r.ok ? 'ok' : <span class="bad">błąd</span>}</td>
            <td>{r.fetched}</td><td>{r.stored}</td><td>{r.duplicates}</td><td>{r.stale}</td><td>{r.gps_jumps}</td>
            <td>{r.matched}</td><td>{r.unmatched}</td><td>{r.rt_vehicles}</td><td>{r.ms} ms</td>
            <td class="wrap bad">{r.error ?? ''}</td></tr>
        )) : <EmptyRow cols={12} cls="empty">jeszcze żadnego odpytania od startu</EmptyRow>}</tbody>
      </table></div>
    </>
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
    <>
      <h2>Logi aplikacji <small>ostatnie linie z pamięci (po restarcie puste)</small></h2>
      <div class="tools">
        <label>poziom <select value={level} onChange={e => setLevel(e.currentTarget.value)}>
          {['ERROR', 'WARN', 'INFO', 'DEBUG'].map(l => <option key={l}>{l}</option>)}
        </select></label>
        <label>szukaj <input placeholder="tekst" value={grep} onInput={e => setGrep(e.currentTarget.value)} /></label>
        <span class="muted">{shown.length} linii</span>
      </div>
      <div class="logs">
        {shown.length ? shown.map((l, i) => <div key={i} class={l.level}>{hms(l.at)} {l.level.padEnd(5)} {l.logger}: {l.message}</div>)
          : <div class="muted">brak linii o tym poziomie</div>}
      </div>
    </>
  );
}

mount(<App />);
