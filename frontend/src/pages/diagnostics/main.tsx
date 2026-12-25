import type { ComponentChildren } from 'preact';
import { useEffect, useRef, useState } from 'preact/hooks';
import { getJson, query } from '../../shared/api';
import { Header, Lamp as StripLamp, mount, Section, Share, StatusItem, StatusStrip, TableBox } from '../../shared/components';
import { ago, bytes, dhms, hms, num, shortTrip } from '../../shared/format';
import { useInterval, useMount } from '../../shared/hooks';
import { t } from '../../shared/i18n';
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

const SECTIONS = Object.entries(t.diagnostics.sections);

function App() {
  const [d, setD] = useState<Diag | null>(null);
  const [err, setErr] = useState('');
  const [auto, setAuto] = useState(true);

  // one at a time: the server does not limit diagnostics, so a slow answer must not let the refreshes pile up
  const loading = useRef(false);
  const load = () => {
    if (loading.current) return;
    loading.current = true;
    getJson<Diag>('/api/diag').then(x => { setD(x); setErr(''); })
      .catch(e => setErr(t.diagnostics.loadError(e)))
      .finally(() => { loading.current = false; });
  };
  useMount(load);
  useInterval(() => { if (auto) load(); }, 5000, true);
  const l = d && lights(d);

  return (
    <>
      <Header page="diagnostics" title={t.diagnostics.title} />
      <StatusStrip>
        {l && <>
          <StripLamp level={l.poll}>API</StripLamp>
          <StripLamp level={l.buses}>{t.diagnostics.buses(l.online)}</StripLamp>
          <StripLamp level={l.db}>{t.diagnostics.db}</StripLamp>
          <StripLamp level={l.timetable}>{t.diagnostics.timetable}</StripLamp>
        </>}
        {err && <StatusItem level="bad">{err}</StatusItem>}
        <span class="spacer" />
        {d && <StatusItem>{t.diagnostics.refreshed(hms(d.now))}</StatusItem>}
        <StatusItem><label><input type="checkbox" checked={auto} onChange={e => setAuto(e.currentTarget.checked)} /> {t.diagnostics.autoRefresh}</label></StatusItem>
      </StatusStrip>
      <nav class="jump-nav">{SECTIONS.map(([id, label]) => <a key={id} href={'#' + id}>{label}</a>)}</nav>
      <main class="page-main">
        {d && l && <>
          <Section id="stan" title={t.diagnostics.state}><Cards d={d} l={l} /></Section>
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
const Ago = ({ iso, s }: { iso: string | null; s: number | null }) => <>{hms(iso)} <span class="muted">{t.diagnostics.ago(ago(s))}</span></>;

function Card({ light, title, children }: { light: Light; title: string; children: ComponentChildren }) {
  return <div class={'card ' + light}><h3><Lamp light={light} /> {title}</h3><dl>{children}</dl></div>;
}

/** a few lines are written out; a long list (all of ZTM is some 290) folds to its count */
function Lines({ lines }: { lines: string[] }) {
  if (lines.length <= 20) return <>{lines.join(', ')}</>;
  return (
    <details class="lines">
      <summary>{t.diagnostics.lineCount(lines.length)}</summary>
      <div>{lines.join(', ')}</div>
    </details>
  );
}

function Cards({ d, l }: { d: Diag; l: ReturnType<typeof lights> }) {
  const p = d.poll, c = d.config, tt = d.timetable;
  const days = d.db?.timetable_days ?? [];
  return (
    <div class="cards">
      <Card light={l.poll} title={t.diagnostics.polling}>
        <Row k={t.diagnostics.lastPoll}><Ago iso={p.last_poll} s={p.last_poll_age_s} /></Row>
        <Row k={t.diagnostics.lastSuccess}><Ago iso={p.last_success} s={p.last_success_age_s} /></Row>
        <Row k={t.diagnostics.failuresInRow}>{p.consecutive_failures ? <span class="bad">{p.consecutive_failures}</span> : '0'}</Row>
        <Row k={t.diagnostics.lastError}>{p.last_error ? <span class="bad">{p.last_error}</span> : '–'}</Row>
      </Card>
      <Card light={l.buses} title={t.diagnostics.busesCard}>
        <Row k={t.diagnostics.onlineNow}>{t.diagnostics.onlineOf(l.online, d.vehicles.length)}</Row>
        <Row k={t.diagnostics.lines}><Lines lines={c.lines} /></Row>
        <Row k={t.diagnostics.pollInterval}>{c.poll_interval_s} s</Row>
        <Row k={t.diagnostics.collectionHours}>{c.collection_hours.length ? c.collection_hours.join(', ') : t.diagnostics.allDay}</Row>
      </Card>
      <Card light={l.db} title={t.diagnostics.database}>
        {d.db_error || !d.db ? <Row k={t.diagnostics.error}><span class="bad">{d.db_error}</span></Row> : <>
          <Row k={t.diagnostics.lastStored}><Ago iso={d.db.last_fetched_at} s={d.db.last_fetched_age_s} /></Row>
          <Row k={t.diagnostics.positionsLastHour}>{d.db.positions_last_hour}</Row>
          <Row k={t.diagnostics.vehiclesLastTenMin}>{d.db.vehicles_last_ten_min}</Row>
          <Row k={t.diagnostics.passagesToday}>{d.db.passages_today}</Row>
          {d.db.storage && <Row k={t.diagnostics.dbSize}>{bytes(d.db.storage.database_bytes)}</Row>}
        </>}
      </Card>
      <Card light={l.timetable} title={t.diagnostics.timetableCard}>
        <Row k={t.diagnostics.loadedDay}>{tt.day ?? '–'}</Row>
        <Row k={t.diagnostics.tripsInMemory}>{tt.trips}</Row>
        <Row k={t.diagnostics.daysInMemory}>{tt.service_dates.map(x => x.slice(5)).join(', ') || '–'}</Row>
        {!tt.has_today && <Row k={t.diagnostics.warning}><span class="bad">{t.diagnostics.noTripsToday}</span></Row>}
        <Row k={t.diagnostics.loadedAt}>{dhms(tt.loaded_at)}</Row>
        {d.db && <Row k={t.diagnostics.storedDays}>{days.length
          ? `${days[0].slice(5)} … ${days[days.length - 1].slice(5)} (${days.length})` : <span class="bad">{t.common.none}</span>}</Row>}
      </Card>
      <Card light="ok" title={t.diagnostics.app}>
        <Row k={t.diagnostics.runningSince}>{dhms(d.started_at)} <span class="muted">({ago(d.uptime_s)})</span></Row>
        <Row k={t.diagnostics.jvmMemory}>{d.jvm.used_mb} / {d.jvm.max_mb} MB</Row>
        <Row k={t.diagnostics.threads}>{d.jvm.threads}</Row>
        <Row k={t.diagnostics.matcherVersion}>{c.matcher_version}</Row>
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
    { id: 'name', label: t.diagnostics.table, value: r => r.name },
    { id: 'rows', label: t.diagnostics.rows, title: t.diagnostics.rowsTitle, num: true, value: r => r.rows, cell: r => num(r.rows) },
    { id: 'data', label: t.diagnostics.data, num: true, value: r => r.data_bytes, cell: r => bytes(r.data_bytes) },
    { id: 'total', label: t.diagnostics.withIndexes, num: true, value: r => r.total_bytes, cell: r => bytes(r.total_bytes) },
    { id: 'share', label: t.diagnostics.share, value: r => r.total_bytes, cell: r => <Share share={r.total_bytes / Math.max(1, s!.database_bytes)} /> },
  ];
  const dayCols: Col<DayRow>[] = [
    { id: 'day', label: t.diagnostics.day, value: x => x.day },
    { id: 'n', label: t.diagnostics.positions, num: true, value: x => x.positions, cell: x => num(x.positions) },
    { id: 'bar', label: '', cell: x => <Share share={x.positions / top} /> },
  ];
  const T = t.diagnostics;
  const sub = s ? T.storageSub(bytes(s.database_bytes)) + (s.span_days != null ? T.span(s.span_days) : '')
    + (s.growth_bytes_per_day != null ? T.growth(bytes(s.growth_bytes_per_day)) : T.noGrowth) : undefined;
  return (
    <Section id="baza" title={t.diagnostics.storage} sub={sub}>
      {!s ? <p class="muted">{d.db_error ? T.dbUnavailable : T.noData}</p> : (
        <div class="two-col">
          <TableBox><DataTable cols={tableCols} rows={s.tables} rowKey={r => r.name} /></TableBox>
          <div>
            <div class="muted box-caption">{T.perDay}</div>
            <TableBox><DataTable cols={dayCols} rows={s.positions_per_day} rowKey={x => x.day} empty={T.noPositions} /></TableBox>
          </div>
        </div>
      )}
    </Section>
  );
}

const PRESENCE = t.diagnostics.presence;
const PRESENCE_ORDER = { missing: 0, stale_gps: 1, online: 2 } as const;
const isProblem = (v: DiagVehicle) => v.presence !== 'online' || v.match_status === 'unmatched' || v.rt_agrees === false;

const VEHICLE_COLS: Col<DiagVehicle>[] = [
  { id: 'veh', label: t.common.vehicle, value: v => v.vehicle },
  { id: 'line', label: t.common.line, value: v => v.line, cls: 'strong' },
  { id: 'brig', label: t.common.brigade, value: v => v.brigade },
  { id: 'api', label: 'API', value: v => PRESENCE_ORDER[v.presence], cell: v => <span class={'badge ' + v.presence}>{PRESENCE[v.presence]}</span> },
  { id: 'gps', label: t.diagnostics.gpsAge, num: true, value: v => v.gps_age_s, cell: v => <span class={v.gps_age_s > 120 ? 'bad' : ''}>{ago(v.gps_age_s)}</span> },
  { id: 'seen', label: t.diagnostics.seenAge, num: true, value: v => v.seen_age_s, cell: v => ago(v.seen_age_s) },
  { id: 'match', label: t.diagnostics.match, value: v => v.match_status, cell: v => v.match_status ?? '–' },
  { id: 'dir', label: t.diagnostics.tripDirection, value: v => v.headsign, cell: v => v.headsign ?? '' },
  { id: 'delay', label: t.diagnostics.delayShort, num: true, value: v => v.delay_min,
    cell: v => (v.delay_min == null ? '' : (v.delay_min > 0 ? '+' : '') + v.delay_min) },
  { id: 'rt', label: 'RT', title: t.diagnostics.rtTitle, value: v => (v.rt_agrees == null ? 2 : v.rt_agrees ? 0 : 1),
    cell: v => (v.rt_agrees == null ? <span class="muted">–</span> : v.rt_agrees ? <span class="good">✓</span> : <span class="bad">✗</span>) },
  { id: 'reason', label: t.common.reason, value: v => v.reason, cls: 'wrap muted', cell: v => v.reason ?? '' },
];

function Vehicles({ list: all }: { list: DiagVehicle[] }) {
  const [filter, setFilter] = useState('problem');
  const list = all.filter(v => filter === 'all' || (filter === 'online' ? v.presence === 'online' : isProblem(v)));
  const count = (k: DiagVehicle['presence']) => all.filter(v => v.presence === k).length;
  return (
    <Section id="autobusy" title={t.diagnostics.busesCard} sub={t.diagnostics.busesSub(count('online'), count('stale_gps'), count('missing'))}
             tools={<label>{t.diagnostics.show} <select value={filter} onChange={e => setFilter(e.currentTarget.value)}>
               <option value="all">{t.diagnostics.showAll(all.length)}</option>
               <option value="online">{t.diagnostics.showOnline(count('online'))}</option>
               <option value="problem">{t.diagnostics.showProblem(all.filter(isProblem).length)}</option>
             </select></label>}>
      <TableBox tall>
        <DataTable cols={VEHICLE_COLS} rows={list} rowKey={v => v.vehicle}
                   empty={all.length ? t.diagnostics.nothingFiltered : t.diagnostics.noVehicles} />
      </TableBox>
    </Section>
  );
}

type SilentRow = Diag['silent'][number];
const SILENT_COLS: Col<SilentRow>[] = [
  { id: 'line', label: t.common.line, value: s => s.line, cls: 'strong' },
  { id: 'brig', label: t.common.brigade, value: s => s.brigade },
  { id: 'trip', label: t.common.trip, value: s => s.trip_id, cls: 'muted', cell: s => shortTrip(s.trip_id) },
  { id: 'dir', label: t.common.direction, value: s => s.headsign },
  { id: 'from', label: t.diagnostics.from, value: s => s.from },
  { id: 'to', label: t.diagnostics.to, value: s => s.to },
  { id: 'veh', label: t.diagnostics.lastVehicle, value: s => s.last_vehicle, cell: s => s.last_vehicle ?? <span class="muted">{t.diagnostics.neverSeen}</span> },
  { id: 'seen', label: t.diagnostics.seenAge, num: true, value: s => s.last_seen_age_s, cell: s => ago(s.last_seen_age_s) },
];

function Silent({ d }: { d: Diag }) {
  return (
    <Section id="milczace" title={t.diagnostics.silent} sub={t.diagnostics.silentSub}>
      <TableBox>
        <DataTable cols={SILENT_COLS} rows={d.silent} rowKey={s => s.trip_id} empty={t.diagnostics.noSilent} />
      </TableBox>
    </Section>
  );
}

const POLL_COLS: Col<PollRow>[] = [
  { id: 'at', label: t.diagnostics.time, value: r => r.at, cell: r => hms(r.at) },
  { id: 'ok', label: t.diagnostics.result, value: r => (r.ok ? 1 : 0), cell: r => (r.ok ? <span class="good">ok</span> : <span class="bad">{t.diagnostics.failed}</span>) },
  { id: 'fetched', label: t.diagnostics.fromApi, title: t.diagnostics.fromApiTitle, num: true, value: r => r.fetched },
  { id: 'stored', label: t.diagnostics.stored, title: t.diagnostics.storedTitle, num: true, value: r => r.stored },
  { id: 'dup', label: t.diagnostics.duplicates, num: true, value: r => r.duplicates },
  { id: 'stale', label: t.diagnostics.staleReadings, num: true, value: r => r.stale },
  { id: 'jumps', label: t.diagnostics.gpsJumps, num: true, value: r => r.gps_jumps },
  { id: 'matched', label: t.diagnostics.matched, num: true, value: r => r.matched },
  { id: 'unmatched', label: t.diagnostics.unmatchedShort, num: true, value: r => r.unmatched },
  { id: 'rt', label: 'GTFS-RT', num: true, value: r => r.rt_vehicles },
  { id: 'ms', label: t.diagnostics.duration, num: true, value: r => r.ms, cell: r => `${r.ms} ms` },
  { id: 'err', label: t.diagnostics.errorCol, value: r => r.error, cls: 'wrap bad', cell: r => r.error ?? '' },
];

function Polls({ d }: { d: Diag }) {
  return (
    <Section id="odpytania" title={t.diagnostics.polls} sub={t.diagnostics.newestFirst}>
      <TableBox>
        <DataTable cols={POLL_COLS} rows={d.poll.recent} rowKey={r => r.at} rowClass={r => (r.ok ? '' : 'failed')}
                   empty={t.diagnostics.noPolls} />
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
    <Section id="logi" title={t.diagnostics.logs} sub={t.diagnostics.logsSub}
             tools={<>
               <label>{t.diagnostics.level} <select value={level} onChange={e => setLevel(e.currentTarget.value)}>
                 {['ERROR', 'WARN', 'INFO', 'DEBUG'].map(l => <option key={l}>{l}</option>)}
               </select></label>
               <label>{t.diagnostics.search} <input placeholder={t.diagnostics.searchPlaceholder} value={grep} onInput={e => setGrep(e.currentTarget.value)} /></label>
               <span class="muted">{t.diagnostics.logLines(shown.length)}</span>
             </>}>
      <div class="logs">
        {shown.length ? shown.map((l, i) => <div key={i} class={l.level}>{hms(l.at)} {l.level.padEnd(5)} {l.logger}: {l.message}</div>)
          : <div class="muted">{t.diagnostics.noLines}</div>}
      </div>
    </Section>
  );
}

mount(<App />);
