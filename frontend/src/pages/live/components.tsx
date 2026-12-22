import { useEffect, useRef, useState } from 'preact/hooks';
import { delayVar, textOnDelay } from '../../shared/delay';
import { DelayPill, Dot, LiveToggle, StatusItem } from '../../shared/components';
import { DataTable, type Col } from '../../shared/table';
import { shortTrip } from '../../shared/format';
import { t } from '../../shared/i18n';
import type { StopDetail } from '../../shared/types';
import { dirVar } from '../../map/busLayer';
import { DelayChart, type ChartPoint } from './DelayChart';
import * as ctl from './controller';
import * as playback from './playback';
import { DateTimeInput24 } from '../../shared/timeinput';
import {
  allLines, atTime, detail, error, hovered, lineOn, MAX_ROUTE_LINES, meta, modeLabel, nextPollAt, note, panelTab, playing, routes, schedNow,
  selection, shownLines, source, speed, speedIndex, SPEEDS, tables, type BusRow, type PanelTab, type UnmatchedRow,
} from './state';

// ---------------------------------------------------------------- the map and what floats on it

/** The map with its legend and the time bar on top; Leaflet owns the inner element, the controller draws on it. */
export function MapView({ timeBar = true }: { timeBar?: boolean }) {
  const el = useRef<HTMLDivElement>(null);
  useEffect(() => ctl.init(el.current!), []);
  return (
    <section class="map-wrap" aria-label={t.live.map}>
      <div class="map live-map" ref={el} />
      <MapLegend />
      {timeBar && <TimeBar />}
    </section>
  );
}

const LEGEND_KEY = 'kiedy.legendOpen';
let legendOpen = !!localStorage.getItem(LEGEND_KEY);

/** routes, delay colours and the symbols, folded into a corner of the map (open or not is remembered) */
function MapLegend() {
  const chosen = shownLines.value ? allLines.value.filter(lineOn).length : null;
  const delays: [number | null, string][] = [-1, 0, 1, 3, 6].map((d, i) => [d, t.live.legendDelays[i]] as [number, string]);
  return (
    <details class="map-overlay legend-box" open={legendOpen}
             onToggle={e => { legendOpen = e.currentTarget.open; localStorage.setItem(LEGEND_KEY, legendOpen ? '1' : ''); }}>
      <summary>{t.live.legend}</summary>
      <div class="legend-section">
        {routes.value.map(r => (
          <div key={r.line + r.direction_id}><span class="swatch" style={{ background: dirVar(r.direction_id) }} />{r.line} → {r.headsign}</div>
        ))}
        {chosen === 0 && <div class="muted">{t.live.noLineChosen}</div>}
        {chosen != null && chosen > MAX_ROUTE_LINES && <div class="muted">{t.live.routesHidden(MAX_ROUTE_LINES)}</div>}
      </div>
      <div class="legend-section legend-delays">
        {delays.map(([d, label]) => <span key={label}><Dot color={delayVar(d)} />{label}</span>)}
      </div>
      <div class="legend-section legend-symbols">
        <div><Sym kind="delay" /> {t.live.symDelay}</div>
        <div><Sym kind="tentative" /> {t.live.symTentative}</div>
        <div><Sym kind="planned" /> {t.live.symPlanned}</div>
        <div><Sym kind="unmatched" /> {t.live.symUnmatched}</div>
      </div>
      <div class="muted legend-hint">{t.live.legendHint}</div>
    </details>
  );
}

const Sym = ({ kind }: { kind: 'delay' | 'tentative' | 'planned' | 'unmatched' }) => (
  <svg class="sym" width="18" height="18" viewBox="0 0 20 20" aria-hidden="true">
    {kind === 'unmatched' ? <circle cx="10" cy="10" r="5" style={{ fill: 'var(--unk)' }} stroke="#fff" stroke-width="1.5" />
      : kind === 'planned' ? <circle cx="10" cy="10" r="7.5" fill="#fff" style={{ stroke: 'var(--dir0)' }} stroke-width="2.5" />
      : <circle cx="10" cy="10" r="8" style={{ fill: 'var(--d1)' }} stroke="#fff" stroke-width="1.5"
                stroke-dasharray={kind === 'tentative' ? '4 2.5' : undefined} />}
  </svg>
);

const speedLabel = (v: number) => (v === 1 ? t.live.realTime : `1 s = ${v < 60 ? v + ' s' : v / 60 + ' min'}`);
const minutesOf = (t: string) => +t.slice(11, 13) * 60 + +t.slice(14, 16);
const hhmm = (m: number) => `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;

/**
 * Over the bottom of the map. Live: pick a moment or replay the last hour. A chosen moment: a slider over the day,
 * ±5 min, playback with its speed, and the data source.
 */
function TimeBar() {
  const at = atTime.value;
  const [drag, setDrag] = useState<number | null>(null);     // the slider's minute while it is dragged
  const pick = (value: string) => { playback.stop(); ctl.setTime(value); };

  if (!at) {
    return (
      <div class="map-overlay timebar compact">
        <span class="muted" title={t.common.warsawTime}>{t.live.moment}{' '}
          <DateTimeInput24 value="" onChange={pick} />
        </span>
        <button onClick={() => playback.start()} title={t.live.replayHour}>▶ {t.live.replayHour}</button>
      </div>
    );
  }

  const minute = drag ?? minutesOf(at);
  return (
    <div class="map-overlay timebar">
      <div class="tb-row">
        <button title={t.live.minutesEarlier} onClick={() => ctl.shiftTime(-5)}>◀ 5</button>
        <button class={'play' + (playing.value ? ' on' : '')} title={t.live.playTitle}
                onClick={() => (playing.value ? playback.stop() : playback.start())}>{playing.value ? '⏸' : '▶'}</button>
        <button title={t.live.minutesLater} onClick={() => ctl.shiftTime(5)}>5 ▶</button>
        <span class="tb-time">{hhmm(minute)}</span>
        <input class="scrub" type="range" min={0} max={1439} step={1} value={minute} aria-label={t.live.hourOfDay}
               onInput={e => setDrag(+e.currentTarget.value)}
               onChange={e => { setDrag(null); pick(at.slice(0, 11) + hhmm(+e.currentTarget.value)); }} />
        <DateTimeInput24 title={t.common.warsawTime} value={at} onChange={pick} />
      </div>
      <div class="tb-row tb-sub">
        <label title={t.live.speedTitle}>{t.live.speed}{' '}
          <input type="range" min={0} max={SPEEDS.length - 1} step={1} value={speedIndex.value}
                 onInput={e => { speedIndex.value = +e.currentTarget.value; }} />{' '}
          <span class="muted">{speedLabel(speed.value)}</span>
        </label>
        <select title={t.live.sourceTitle} value={source.value} onChange={e => ctl.setSource(e.currentTarget.value as '' | 'schedule')}>
          <option value="">{t.live.sourceDefault}</option>
          <option value="schedule">{t.live.sourceSchedule}</option>
        </select>
        {modeLabel.value && <span class="mode">{modeLabel.value}</span>}
      </div>
    </div>
  );
}

// ---------------------------------------------------------------- header and status strip

/** "Na żywo" and, while live, whether to show real positions or the timetable's */
export function LiveControls() {
  const live = !atTime.value, sched = schedNow.value;
  return (
    <span class="status-item live-controls">
      <LiveToggle on={live} dotOn={live && !sched} onToggle={ctl.toggleLive}
                  dotTitle={t.live.liveDotTitle} />
      {live && (
        <span class="seg" title={t.live.nowWhat}>
          <button class={sched ? '' : 'on'} aria-pressed={!sched} onClick={() => ctl.setSchedNow(false)}>{t.live.real}</button>
          <button class={sched ? 'on' : ''} aria-pressed={sched} onClick={() => ctl.setSchedNow(true)}
                  title={t.live.byScheduleTitle}>{t.live.bySchedule}</button>
        </span>
      )}
    </span>
  );
}

/** everything the strip says about the data: last poll, next poll, counts, errors and notes */
export function Status() {
  const tb = tables.value, n = tb.buses.length, u = tb.unmatched.length;
  return (
    <>
      <LiveControls />
      {!atTime.value && meta.value && <StatusItem>{meta.value}</StatusItem>}
      <NextPoll />
      <StatusItem>{t.live.vehicles(n)}</StatusItem>
      <StatusItem level={u ? 'warn' : undefined}>{t.live.unmatchedCount(u)}</StatusItem>
      {error.value && <StatusItem level="bad">{error.value}</StatusItem>}
      {note.value && <StatusItem><span class="note">{note.value}</span></StatusItem>}
    </>
  );
}

/** countdown to the server's next poll of the city API (the time comes from the server, so clock skew does not matter) */
function NextPoll() {
  const [, tick] = useState(0);
  useEffect(() => { const id = setInterval(() => tick(n => n + 1), 250); return () => clearInterval(id); }, []);
  const at = nextPollAt.value;
  if (atTime.value || schedNow.value || at == null) return null;
  const left = Math.ceil((at - Date.now()) / 1000);
  return left > 0 ? <StatusItem level="ok">{t.live.nextPoll(left)}</StatusItem>
    : left > -30 ? <StatusItem>{t.live.polling}</StatusItem>
    : <StatusItem level="warn" title={t.live.noPollsTitle}>{t.live.noPolls}</StatusItem>;
}

/** Which lines are drawn: one button that opens a searchable, scrollable list of toggles (there can be hundreds of lines). */
export function LinePicker() {
  const lines = allLines.value, shown = shownLines.value;
  const [open, setOpen] = useState(false);
  const [q, setQ] = useState('');
  const root = useRef<HTMLSpanElement>(null);
  useEffect(() => {
    if (!open) return;
    const away = (e: Event) => { if (root.current && !root.current.contains(e.target as Node)) setOpen(false); };
    const esc = (e: KeyboardEvent) => { if (e.key === 'Escape') setOpen(false); };
    document.addEventListener('pointerdown', away);
    document.addEventListener('keydown', esc);
    return () => { document.removeEventListener('pointerdown', away); document.removeEventListener('keydown', esc); };
  }, [open]);
  if (!lines.length || !shown) return null;
  const toggle = (l: string) => {
    const next = new Set(shown);
    if (next.has(l)) next.delete(l); else next.add(l);
    ctl.showLines(next);
  };
  const needle = q.trim().toLowerCase();
  const visible = needle ? lines.filter(l => l.toLowerCase().startsWith(needle)) : lines;
  const count = lines.filter(l => shown.has(l)).length;
  // a short list stays inline, as before; a long one goes into the dropdown
  const label = count === lines.length ? t.live.allLinesCount(count) : t.live.linesCount(count, lines.length);
  return (
    <span class="linepick" title={t.live.linesTitle} ref={root}>
      <button class="linepick-toggle" aria-expanded={open} aria-haspopup="true" onClick={() => setOpen(!open)}>{label} ▾</button>
      {open && (
        <div class="linepick-pop">
          <div class="linepick-bar">
            <input type="search" value={q} placeholder={t.live.linesSearch} aria-label={t.live.linesSearch}
              onInput={e => setQ(e.currentTarget.value)} />
            <button class="all" onClick={() => ctl.showLines(new Set([...shown, ...visible]))}>{needle ? t.live.addFound : t.live.allLines}</button>
            <button class="all" onClick={() => ctl.showLines(new Set(needle ? [...shown].filter(l => !visible.includes(l)) : []))}>{needle ? t.live.removeFound : t.live.noLines}</button>
          </div>
          <div class="linepick-grid">
            {visible.map(l => <button key={l} class={shown.has(l) ? 'on' : ''} aria-pressed={shown.has(l)} onClick={() => toggle(l)}>{l}</button>)}
            {!visible.length && <span class="muted">{t.live.noSuchLine}</span>}
          </div>
        </div>
      )}
    </span>
  );
}

// ---------------------------------------------------------------- the side panel

const PANEL_KEY = 'kiedy.panelWidth';

/** The tables beside the map, in tabs; its left edge can be dragged to make it wider. */
export function SidePanel({ dayLinks = true }: { dayLinks?: boolean }) {
  const ref = useRef<HTMLElement>(null);
  useEffect(() => {
    const w = Number(localStorage.getItem(PANEL_KEY));
    if (w) ref.current!.parentElement!.style.setProperty('--panel-w', w + 'px');
  }, []);
  const startResize = (e: PointerEvent) => {
    const handle = e.currentTarget as HTMLElement, body = ref.current!.parentElement!;
    handle.setPointerCapture(e.pointerId);
    const move = (ev: PointerEvent) => {
      const w = Math.round(Math.min(Math.max(window.innerWidth - ev.clientX, 340), window.innerWidth - 320));
      body.style.setProperty('--panel-w', w + 'px');
      localStorage.setItem(PANEL_KEY, String(w));
    };
    const up = () => { handle.removeEventListener('pointermove', move); handle.removeEventListener('pointerup', up); };
    handle.addEventListener('pointermove', move);
    handle.addEventListener('pointerup', up);
  };

  const tb = tables.value, tab = panelTab.value;
  const tabs: [PanelTab, string, number | null][] = [
    ['buses', t.live.tabBuses, tb.buses.length], ['unmatched', t.live.tabUnmatched, tb.unmatched.length], ['detail', t.live.tabDetail, null],
  ];
  return (
    <aside class="side-panel" ref={ref}>
      <div class="resize-handle" title={t.live.resize} onPointerDown={startResize} />
      <nav class="tabs" role="tablist">
        {tabs.map(([id, label, count]) => (
          <button key={id} role="tab" aria-selected={tab === id} class={tab === id ? 'on' : ''} onClick={() => { panelTab.value = id; }}>
            {label}{count != null && <span class="count">{count}</span>}
            {id === 'detail' && selection.value && <span class="sel-dot" title={t.live.selectedTrip} />}
          </button>
        ))}
      </nav>
      <div class="panel-body">
        {tab === 'buses' ? <BusTable /> : tab === 'unmatched' ? <UnmatchedTable /> : <TripDetailView dayLinks={dayLinks} />}
      </div>
    </aside>
  );
}

const isSelectedRow = (b: BusRow) => {
  const s = selection.value;
  return !!s && !!b.select && s.kind === b.select.kind && s.id === b.select.id;
};

const age = (s: number | undefined) => s != null && <span class={s > 120 ? 'stale' : ''}>{s} s</span>;

const BUS_COLS: Col<BusRow>[] = [
  { id: 'line', label: t.common.line, value: b => b.line, cls: 'strong' },
  { id: 'dir', label: t.common.direction, value: b => b.direction, cls: 'ellip' },
  { id: 'brig', label: t.common.brigadeShort, title: t.common.brigade, value: b => b.brigade },
  { id: 'veh', label: t.common.vehicle, value: b => b.vehicle, cell: b => b.vehicle ?? '–' },
  { id: 'delay', label: t.live.vsTimetable, title: t.live.vsTimetableTitle, num: true, value: b => b.delay,
    cell: b => <><DelayPill d={b.delay} />{!b.lastStop && b.delay != null && b.delayNote && <div class="muted sub">{b.delayNote}</div>}</> },
  { id: 'enroute', label: t.live.enRoute, title: t.live.enRouteTitle, num: true, value: b => b.enRoute,
    cell: b => <span title={b.enRouteTitle}><DelayPill d={b.enRoute} />{b.enRouteFrom && <div class="muted sub enroute-since">{t.live.sinceShort(b.enRouteFrom)}</div>}</span> },
  { id: 'stop', label: t.live.colLastStop, value: b => b.lastStop, cls: 'ellip',
    cell: b => b.lastStop || <span class="muted">{b.lastStopNote}</span> },
  { id: 'sched', label: t.common.scheduled, value: b => b.scheduled, cell: b => b.scheduled ?? '' },
  { id: 'act', label: t.live.colActual, value: b => b.actual, cell: b => <>{b.actual ?? ''} {b.method && <span class="muted">{b.method}</span>}</> },
  { id: 'age', label: t.live.colAge, title: t.live.colAgeTitle, num: true, value: b => b.ageS, cell: b => age(b.ageS) },
  { id: 'trip', label: t.common.trip, value: b => b.tripId, cell: b => shortTrip(b.tripId) },
  { id: 'rt', label: 'GTFS-RT', title: t.live.colRtTitle,
    value: b => (b.rt ? (b.rt.agrees == null ? 2 : b.rt.agrees ? 0 : 1) : null),
    cell: b => b.rt && (b.rt.agrees == null ? <span class="muted">{t.common.none}</span>
      : b.rt.agrees ? <span class="good">✓</span> : <span class="bad">✗ {shortTrip(b.rt.tripId)}</span>) },
];

function BusTable() {
  return (
    <DataTable cols={BUS_COLS} rows={tables.value.buses} rowKey={b => b.key} empty={t.live.noVehicles}
               rowTitle={b => b.title} rowClass={b => (b.tentative ? 'tent' : '') + (isSelectedRow(b) ? ' sel' : '')}
               onRow={b => ctl.selectRow(b.select)}
               onHover={b => { hovered.value = b?.mapKey ?? null; }} isHovered={b => hovered.value === b.mapKey} />
  );
}

const UNMATCHED_COLS: Col<UnmatchedRow>[] = [
  { id: 'line', label: t.common.line, value: v => v.line, cls: 'strong' },
  { id: 'brig', label: t.common.brigadeShort, value: v => v.brigade },
  { id: 'veh', label: t.common.vehicle, value: v => v.vehicle },
  { id: 'reason', label: t.common.reason, value: v => v.reason },
  { id: 'age', label: t.live.colAge, num: true, value: v => v.ageS, cell: v => age(v.ageS) },
  { id: 'rt', label: t.live.colRtTrip, value: v => v.rtTripId, cell: v => v.rtTripId !== undefined && shortTrip(v.rtTripId) },
];

function UnmatchedTable() {
  return (
    <DataTable cols={UNMATCHED_COLS} rows={tables.value.unmatched} rowKey={v => v.key}
               onHover={v => { hovered.value = v?.mapKey ?? null; }} isHovered={v => hovered.value === v.mapKey} />
  );
}

const minutes = (hm: string) => Number(hm.slice(0, 2)) * 60 + Number(hm.slice(3, 5));
const range = (f: { at: string; p10: string | null; p90: string | null }) => (f.p10 && f.p90 ? `${f.p10}–${f.p90}` : f.at);

/**
 * The forecast shown for a stop: for one ahead the current one; for a passed one the forecast made about 15 minutes
 * before the bus came, with whether the bus came within its range (null without a range).
 */
function shownForecast(s: StopDetail): { f: { at: string; p10: string | null; p90: string | null }; hit: boolean | null } | null {
  const issued = s.issued ?? [];
  if (s.actual && issued.length) {
    const came = minutes(s.actual);
    const f = issued.reduce((a, b) => Math.abs(came - minutes(b.issued) - 15) < Math.abs(came - minutes(a.issued) - 15) ? b : a);
    return { f, hit: f.p10 && f.p90 ? came >= minutes(f.p10) && came <= minutes(f.p90) + 0.99 : null };
  }
  return s.forecast ? { f: s.forecast, hit: null } : null;
}

/** ✓ when the bus came within the forecast range, ✗ when it did not; nothing for a stop ahead or a forecast without a range */
function HitCell({ s }: { s: StopDetail }) {
  const hit = shownForecast(s)?.hit ?? null;
  return hit === null ? null
    : <span class={hit ? 'muted' : ''} title={hit ? t.common.forecastHitYes : t.common.forecastHitNo}>{hit ? '✓' : '✗'}</span>;
}

/** The forecast cell: the arrival range. Hovering lists every forecast kept for the stop. */
function ForecastCell({ s }: { s: StopDetail }) {
  const issued = s.issued ?? [];
  const history = issued.length
    ? t.live.forecastIssuedTitle + '\n' + issued.map(f => `${f.issued}: ${range(f)}`).join('\n')
    : undefined;
  const shown = shownForecast(s);
  return shown ? <span title={history}>{range(shown.f)}</span> : <span class="muted" title={history}>–</span>;
}

/** minutes after the scheduled time, across midnight too */
const minutesLate = (time: string, scheduled: string) => {
  let d = minutes(time) - minutes(scheduled);
  if (d < -720) d += 1440;
  if (d > 720) d -= 1440;
  return d;
};
/** 5, 2.5, −1 (a real minus sign) */
const num = (n: number) => (n < 0 ? '−' : '') + (Number.isInteger(n) ? Math.abs(n) : Math.abs(n).toFixed(1));

/**
 * The forecast as a delay against the timetable: a pill in the delay's colour (of the forecast time itself) that says
 * the middle of the range and half its width against the timetable, e.g. 5 ± 2 min.
 */
function ForecastDelayCell({ s }: { s: StopDetail }) {
  const shown = shownForecast(s);
  if (!shown) return <span class="muted">–</span>;
  const { f } = shown;
  const mid = minutesLate(f.at, s.scheduled);
  // the range's middle and half its width: 5 ± 2 min is the same range as 3 to 7 min late
  const text = f.p10 && f.p90
    ? `${num((minutesLate(f.p10, s.scheduled) + minutesLate(f.p90, s.scheduled)) / 2)} ± ${num((minutesLate(f.p90, s.scheduled) - minutesLate(f.p10, s.scheduled)) / 2)} min`
    : `${num(mid)} min`;
  return <span class="pill" style={{ background: delayVar(mid), color: textOnDelay(mid) }}>{text}</span>;
}

const STOP_COLS: Col<StopDetail>[] = [
  { id: 'seq', label: '#', num: true, value: s => s.seq },
  { id: 'name', label: t.live.colStop, value: s => s.name, cell: s => <>{s.name}{s.request_stop && <span class="muted">{t.live.requestStopShort}</span>}</> },
  { id: 'sched', label: t.common.scheduled, value: s => s.scheduled },
  { id: 'fc', label: t.common.forecast, title: t.common.forecastRangeTitle,
    cell: s => <ForecastCell s={s} /> },
  { id: 'act', label: t.live.colActual, value: s => s.actual, cell: s => s.actual ?? '' },
  { id: 'method', label: t.live.colMethod, value: s => s.method, cls: 'muted', cell: s => s.method ?? '' },
  { id: 'delay', label: t.common.delay, num: true, value: s => s.delay_min, cell: s => <DelayPill d={s.delay_min} empty="" /> },
  { id: 'fcdelay', label: t.common.forecastDelay, title: t.common.forecastDelayTitle, num: true,
    cell: s => <ForecastDelayCell s={s} /> },
  { id: 'fchit', label: t.common.forecastHit, title: t.common.forecastHitTitle, cell: s => <HitCell s={s} /> },
];

/** a stop as the delay chart draws it: the same delay and forecast as the table's columns */
function chartPoint(s: StopDetail): ChartPoint {
  const shown = shownForecast(s);
  const f = shown?.f;
  const late = (hm: string | null | undefined) => (hm ? minutesLate(hm, s.scheduled) : null);
  return {
    seq: s.seq, name: s.name, scheduled: s.scheduled, actual: s.actual, delay: s.delay_min,
    lo: late(f?.p10), hi: late(f?.p90), mid: late(f?.at), hit: shown?.hit ?? null,
  };
}

/**
 * The day chart of the bus driving the selected trip (/autobus), when the bus is known: the live vehicle, or the
 * recorded bus on that trip at the chosen moment. The day is the trip's service day (its id starts with it).
 */
function dayLink(tripId: string): string | null {
  const sel = selection.value;
  const vehicle = sel?.kind === 'vehicle' ? sel.id
    : tables.value.buses.find(b => b.tripId === tripId && b.vehicle)?.vehicle ?? null;
  if (!vehicle) return null;
  const date = /^\d{4}-\d{2}-\d{2}/.exec(tripId)?.[0];
  return '/autobus?' + new URLSearchParams(date ? { vehicle, date } : { vehicle });
}

/** The delay taken apart: against the timetable = what it was at the first measured stop + what was lost on the road. */
function DelaySplit({ stops }: { stops: StopDetail[] }) {
  const measured = stops.filter(s => s.delay_min != null);
  if (measured.length < 2) return null;
  const first = measured[0], last = measured[measured.length - 1];
  return (
    <div class="delay-split">
      <span title={t.live.vsTimetableTitle}><span class="muted">{t.live.vsTimetable}</span> <DelayPill d={last.delay_min} /></span>
      <span class="muted">=</span>
      <span><span class="muted">{first === stops[0] ? t.live.atDeparture : t.live.atStop(first.name)}</span> <DelayPill d={first.delay_min} /></span>
      <span class="muted">+</span>
      <span title={t.live.enRouteTitle}><span class="muted">{t.live.enRoute}</span> <DelayPill d={last.delay_min! - first.delay_min!} /></span>
    </div>
  );
}

/** the selected trip's stops: timetable, forecast and what was measured */
function TripDetailView({ dayLinks }: { dayLinks: boolean }) {
  const d = detail.value;
  if (!d) {
    return <p class="panel-hint muted">{selection.value ? t.common.loading : t.live.detailHint}</p>;
  }
  if ('message' in d) return <p class="panel-hint muted">{d.message}</p>;
  const trip = d.trip;
  const lastMeasured = trip.stops.reduce((m, s) => (s.actual ? s.seq : m), -1);
  return (
    <>
      <div class="detail-head">
        <div>
          <div class="detail-title"><span class="line-badge">{trip.line}</span> → {trip.direction}</div>
          <div class="muted detail-sub">{d.title} · {t.live.brigadeTip(trip.brigade)} · <span title={trip.trip_id}>{shortTrip(trip.trip_id)}</span>
            {dayLinks && dayLink(trip.trip_id) && <> · <a href={dayLink(trip.trip_id)!} title={t.bus.dayLinkTitle}>{t.bus.dayLink}</a></>}</div>
        </div>
        <button class="close" title={t.live.close} onClick={ctl.clearSelection}>✕</button>
      </div>
      <DelaySplit stops={trip.stops} />
      <DelayChart points={trip.stops.map(chartPoint)} />
      <DataTable cols={STOP_COLS} rows={trip.stops} rowKey={s => String(s.seq)}
                 rowClass={s => (s.seq === lastMeasured ? 'cur' : s.actual ? '' : 'future')} />
    </>
  );
}
