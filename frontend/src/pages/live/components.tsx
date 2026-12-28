import { useEffect, useRef, useState } from 'preact/hooks';
import { signal } from '@preact/signals';
import { isTram } from '../../shared/lines';
import { delayVar, textOnDelay } from '../../shared/delay';
import { forecastHit, ForecastTime, HitMark, minutes, minutesLate, range } from '../../shared/forecast';
import { useRetention } from '../../shared/retention';
import { clock, DelayPill, Dot, isDev, LiveToggle, methodNote, StatusItem, viewPath } from '../../shared/components';
import { DataTable, type Col } from '../../shared/table';
import { shortTrip } from '../../shared/format';
import { t } from '../../shared/i18n';
import type { StopDetail, TripDetail } from '../../shared/types';
import { dirVar } from '../../map/busLayer';
import { DelayChart, type ChartPoint } from './DelayChart';
import * as ctl from './controller';
import * as playback from './playback';
import { DateTimeInput24 } from '../../shared/timeinput';
import {
  allLines, atTime, detail, error, hovered, lineOn, MAX_ROUTE_LINES, meta, modeLabel, nextPollAt, note, offline, panelTab, playing, routes,
  schedNow,  selection, sheet, shownLines, source, speed, speedIndex, SPEEDS, tables, type BusRow, type PanelTab, type Sheet, type UnmatchedRow,
} from './state';

// ---------------------------------------------------------------- the map and what floats on it

/** The map with its legend and the time bar on top; Leaflet owns the inner element, the controller draws on it. */
export function MapView({ tripUrl }: { tripUrl?: string }) {
  const el = useRef<HTMLDivElement>(null);
  useEffect(() => ctl.init(el.current!, tripUrl), []);
  return (
    <section class="map-wrap" aria-label={t.live.map}>
      <div class="map live-map" ref={el} />
      <MapLegend />
      <TimeBar />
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
        <div><span class="tram-badge">17</span> {t.live.symTram}</div>
        <div><Sym kind="tentative" /> {t.live.symTentative}</div>
        <div><Sym kind="planned" /> {t.live.symPlanned}</div>
        <div><Sym kind="lost" /> {t.live.symLost}</div>
        <div><Sym kind="unmatched" /> {t.live.symUnmatched}</div>
      </div>
      <div class="muted legend-hint">{t.live.legendHint}</div>
    </details>
  );
}

const Sym = ({ kind }: { kind: 'delay' | 'tentative' | 'planned' | 'lost' | 'unmatched' }) => (
  <svg class="sym" width="18" height="18" viewBox="0 0 20 20" aria-hidden="true">
    {kind === 'unmatched' ? <circle cx="10" cy="10" r="5" style={{ fill: 'var(--unk)' }} stroke="#fff" stroke-width="1.5" />
      : kind === 'planned' ? <circle cx="10" cy="10" r="7.5" fill="#fff" style={{ stroke: 'var(--dir0)' }} stroke-width="2.5" />
      : <circle cx="10" cy="10" r="8" style={{ fill: kind === 'lost' ? 'var(--unk)' : 'var(--d1)' }} stroke="#fff" stroke-width="1.5"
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
  const live = !atTime.value, sched = schedNow.value || offline.value;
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

/** everything the strip says about the data: last poll, next poll, counts, errors and notes; on phones only what went wrong and the notes (the counts are on the panel's tabs) */
export function Status() {
  const tb = tables.value, n = tb.buses.length, u = tb.unmatched.length;
  const kept = useRetention();
  return (
    <>
      <LiveControls />
      {!atTime.value && offline.value && <span class="status-item offline-alert"><b>{t.live.offline}</b> {t.live.offlineShowing}</span>}
      {!atTime.value && meta.value && <StatusItem wide>{meta.value}</StatusItem>}
      {atTime.value && kept && <StatusItem>{t.retention.positions(kept.positions_days)}</StatusItem>}
      <NextPoll />
      <StatusItem wide>{t.live.vehicles(n)}</StatusItem>
      <StatusItem wide level={u ? 'warn' : undefined}>{t.live.unmatchedCount(u)}</StatusItem>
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
  return left > 0 ? <StatusItem wide level="ok">{t.live.nextPoll(left)}</StatusItem>
    : left > -30 ? <StatusItem wide>{t.live.polling}</StatusItem>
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
  // with every line on, a click leaves only that one; then clicks add and remove, and removing the last shows all again
  const toggle = (l: string) => {
    if (lines.every(x => shown.has(x))) return ctl.showLines(new Set([l]));
    const next = new Set(shown);
    if (next.has(l)) next.delete(l); else next.add(l);
    ctl.showLines(next.size ? next : new Set(lines));
  };
  const needle = q.trim().toLowerCase();
  const trams = lines.filter(isTram), others = lines.filter(l => !isTram(l));
  const visible = [...trams, ...others].filter(l => l.toLowerCase().startsWith(needle));
  const count = lines.filter(l => shown.has(l)).length;
  const label = count === lines.length ? t.live.allLinesCount(count) : t.live.linesCount(count, lines.length);
  return (
    <span class={'linepick' + (count === lines.length ? ' all-lines' : '')} title={t.live.linesTitle} ref={root}>
      <button class="linepick-toggle" aria-expanded={open} aria-haspopup="true" onClick={() => setOpen(!open)}>
        <svg width="20" height="20" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
          <path d="M6 2h12a3 3 0 0 1 3 3v12a2 2 0 0 1-1 1.7V21a1 1 0 0 1-1 1h-1a1 1 0 0 1-1-1v-2H7v2a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-2.3A2 2 0 0 1 3 17V5a3 3 0 0 1 3-3Zm-1 5v5h14V7H5Zm2.5 7a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3Zm9 0a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3Z" />
        </svg>
        <span class="linepick-text">{t.live.pickLines}</span><span class="linepick-count">{label}</span><span class="linepick-caret" aria-hidden="true">▾</span>
      </button>
      {open && (
        <div class="linepick-pop">
          <div class="linepick-bar">
            <input type="search" value={q} placeholder={t.live.linesSearch} aria-label={t.live.linesSearch}
              onInput={e => setQ(e.currentTarget.value)} />
            <button class="all" onClick={() => ctl.showLines(new Set([...shown, ...visible]))}>{needle ? t.live.addFound : t.live.allLines}</button>
            <button class="all" onClick={() => ctl.showLines(new Set(needle ? [...shown].filter(l => !visible.includes(l)) : []))}>{needle ? t.live.removeFound : t.live.noLines}</button>
          </div>
          {!needle && trams.length > 0 && (
            <div class="linepick-bar">
              <button class="all" onClick={() => ctl.showLines(new Set(trams))}>{t.live.onlyTrams}</button>
              <button class="all" onClick={() => ctl.showLines(new Set(others))}>{t.live.onlyBuses}</button>
            </div>
          )}
          <div class="linepick-grid">
            {visible.map(l => <button key={l} class={[shown.has(l) && 'on', isTram(l) && 'tram'].filter(Boolean).join(' ')} aria-pressed={shown.has(l)} onClick={() => toggle(l)}>{l}</button>)}
            {!visible.length && <span class="muted">{t.live.noSuchLine}</span>}
          </div>
        </div>
      )}
    </span>
  );
}

// ---------------------------------------------------------------- the side panel

const PANEL_KEY = 'kiedy.panelWidth';

/**
 * Narrow screens: the bar on top of the panel, which is a sheet over the map there. Dragging it moves the sheet and
 * lets go at the nearest of its three heights; a tap opens it one step, and folds it from the full height.
 */
function SheetHandle() {
  const start = (e: PointerEvent) => {
    const handle = e.currentTarget as HTMLElement, panel = handle.parentElement!, body = panel.parentElement!;
    const y0 = e.clientY, h0 = panel.offsetHeight, max = body.clientHeight;
    let moved = false;
    handle.setPointerCapture(e.pointerId);
    const move = (ev: PointerEvent) => {
      if (!moved && Math.abs(ev.clientY - y0) < 6) return;
      moved = true;
      panel.style.transition = 'none';
      panel.style.height = Math.min(Math.max(h0 + y0 - ev.clientY, 60), max) + 'px';
    };
    const end = (ev: PointerEvent) => {
      handle.removeEventListener('pointermove', move);
      handle.removeEventListener('pointerup', end);
      handle.removeEventListener('pointercancel', end);
      const share = panel.offsetHeight / max;
      panel.style.transition = panel.style.height = '';       // back to the height of the class
      if (moved) sheet.value = share < .3 ? 'peek' : share < .72 ? 'half' : 'full';
      else if (ev.type === 'pointerup') step();
    };
    handle.addEventListener('pointermove', move);
    handle.addEventListener('pointerup', end);
    handle.addEventListener('pointercancel', end);
  };
  const step = () => { sheet.value = ({ peek: 'half', half: 'full', full: 'peek' } as Record<Sheet, Sheet>)[sheet.value]; };
  return (
    <button class="sheet-handle" aria-label={t.live.sheet} aria-expanded={sheet.value !== 'peek'} onPointerDown={start}
            onKeyDown={e => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); step(); } }} />
  );
}

/** The tables beside the map, in tabs; its left edge can be dragged to make it wider. On narrow screens a sheet over the map. */
/** dev: with what only the developer's view shows: trip numbers, the GTFS-RT comparison and the day chart's link */
export function SidePanel({ dev = true }: { dev?: boolean }) {
  const ref = useRef<HTMLElement>(null);
  useEffect(() => {
    const w = Number(localStorage.getItem(PANEL_KEY));
    if (w) ref.current!.parentElement!.style.setProperty('--panel-w', Math.max(w, 380) + 'px');
  }, []);
  const startResize = (e: PointerEvent) => {
    const handle = e.currentTarget as HTMLElement, body = ref.current!.parentElement!;
    handle.setPointerCapture(e.pointerId);
    const move = (ev: PointerEvent) => {
      const w = Math.round(Math.min(Math.max(window.innerWidth - ev.clientX, 380), window.innerWidth - 320));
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
    <aside class={'side-panel sheet-' + sheet.value} ref={ref}>
      <SheetHandle />
      <div class="resize-handle" title={t.live.resize} onPointerDown={startResize} />
      <nav class="tabs" role="tablist">
        {tabs.map(([id, label, count]) => (
          <button key={id} role="tab" aria-selected={tab === id} class={tab === id ? 'on' : ''} onClick={() => { panelTab.value = id; if (sheet.value === 'peek') sheet.value = 'half'; }}>
            {label}{count != null && <span class="count">{count}</span>}
            {id === 'detail' && selection.value && <span class="sel-dot" title={t.live.selectedTrip} />}
          </button>
        ))}
      </nav>
      <div class="panel-body" key={tab}>
        {tab === 'buses' ? <BusTable dev={dev} /> : tab === 'unmatched' ? <UnmatchedTable dev={dev} /> : <TripDetailView dev={dev} />}
      </div>
    </aside>
  );
}

/**
 * On a computer the panel is narrow for all these values, so related ones share a column, one above the other,
 * and nothing has to be scrolled sideways. Phones and tablets keep their own columns (`wide` ones hidden on phones).
 */
const desktopQuery = matchMedia('(min-width: 901px)');
const desktop = signal(desktopQuery.matches);
desktopQuery.addEventListener('change', e => { desktop.value = e.matches; });

const byId = <R,>(cols: Col<R>[], id: string) => cols.find(c => c.id === id)!;

const isSelectedRow = (b: BusRow) => {
  const s = selection.value;
  return !!s && !!b.select && s.kind === b.select.kind && s.id === b.select.id;
};

const age = (s: number | undefined) => s != null && <span class={s > 120 ? 'stale' : ''}>{s} s</span>;

const BUS_COLS: Col<BusRow>[] = [
  { id: 'line', label: t.common.line, value: b => b.line, cls: 'strong' },
  { id: 'dir', label: t.common.direction, value: b => b.direction, cls: 'ellip',
    cell: b => <>{b.direction}<div class="muted sub narrow-only">{b.lastStop ? `${b.lastStop}${b.actual ? ' · ' + clock(b.actual) : ''}` : b.lastStopNote}</div></> },
  { id: 'brig', label: t.common.brigadeShort, title: t.common.brigade, value: b => b.brigade, wide: true },
  { id: 'veh', label: t.common.vehicle, value: b => b.vehicle, cell: b => b.vehicle ?? '–', wide: true },
  { id: 'delay', label: t.live.vsTimetable, title: t.live.vsTimetableTitle, num: true, value: b => b.delay,
    cell: b => <><DelayPill d={b.delay} />{!b.lastStop && b.delay != null && b.delayNote && <div class="muted sub">{b.delayNote}</div>}
      {b.lostSince && <div class="no-signal sub" title={t.live.noSignalTitle}>{t.live.noSignalSince(b.lostSince)}</div>}</> },
  { id: 'enroute', label: t.live.enRoute, title: t.live.enRouteTitle, num: true, value: b => b.enRoute,
    cell: b => <span title={b.enRouteTitle}><DelayPill d={b.enRoute} />{b.enRouteFrom && <div class="muted sub enroute-since">{t.live.sinceShort(b.enRouteFrom)}</div>}</span> },
  { id: 'stop', label: t.live.colLastStop, value: b => b.lastStop, cls: 'ellip', wide: true,
    cell: b => b.lastStop || <span class="muted">{b.lastStopNote}</span> },
  { id: 'sched', label: t.common.scheduled, value: b => b.scheduled, cell: b => b.scheduled ?? '', wide: true },
  { id: 'act', label: t.live.colActual, value: b => b.actual, wide: true, cell: b => <>{b.actual && clock(b.actual)} {methodNote(b.method) && <span class="muted">{b.method}</span>}</> },
  { id: 'age', label: t.live.colAge, title: t.live.colAgeTitle, num: true, value: b => b.ageS, cell: b => age(b.ageS), wide: true },
  { id: 'trip', label: t.common.trip, value: b => b.tripId, cell: b => shortTrip(b.tripId), wide: true },
  { id: 'rt', label: 'GTFS-RT', title: t.live.colRtTitle, wide: true,
    value: b => (b.rt ? (b.rt.agrees == null ? 2 : b.rt.agrees ? 0 : 1) : null),
    cell: b => b.rt && (b.rt.agrees == null ? <span class="muted">{t.common.none}</span>
      : b.rt.agrees ? <span class="good">✓</span> : <span class="bad">✗ {shortTrip(b.rt.tripId)}</span>) },
];

const busColsDesktop = (dev: boolean): Col<BusRow>[] => [
  byId(BUS_COLS, 'line'),
  { ...byId(BUS_COLS, 'dir'), cls: 'main', cell: b => (
    <>
      {b.direction}
      <div class="muted sub">{b.lastStop || b.lastStopNote}</div>
      <div class="muted sub">
        {[t.live.brigadeTip(b.brigade), b.vehicle, dev && shortTrip(b.tripId)].filter(Boolean).join(' · ')}
        {b.ageS != null && <> · {age(b.ageS)}</>}
        {dev && b.rt && b.rt.agrees != null && <span title={t.live.colRtTitle}> · GTFS-RT {byId(BUS_COLS, 'rt').cell!(b)}</span>}
      </div>
    </>
  ) },
  { ...byId(BUS_COLS, 'sched'), label: <>{t.common.scheduled}<br />{t.live.colActual}</>,
    cell: b => <>{b.scheduled ?? ''}<div>{b.actual && clock(b.actual)}</div>{methodNote(b.method) && <div class="muted sub">{b.method}</div>}</> },
  byId(BUS_COLS, 'delay'),
  byId(BUS_COLS, 'enroute'),
];

const BUS_DESKTOP = { dev: busColsDesktop(true), public: busColsDesktop(false) };
const BUS_PUBLIC = BUS_COLS.filter(c => c.id !== 'trip' && c.id !== 'rt');

function BusTable({ dev }: { dev: boolean }) {
  return (
    <DataTable cols={desktop.value ? BUS_DESKTOP[dev ? 'dev' : 'public'] : dev ? BUS_COLS : BUS_PUBLIC} rows={tables.value.buses} rowKey={b => b.key} empty={t.live.noVehicles}
               rowTitle={dev ? b => b.title : undefined} rowClass={b => (b.tentative ? 'tent' : '') + (isSelectedRow(b) ? ' sel' : '')}
               onRow={b => ctl.selectRow(b.select)}
               onHover={b => { hovered.value = b?.mapKey ?? null; }} isHovered={b => hovered.value === b.mapKey} />
  );
}

const UNMATCHED_COLS: Col<UnmatchedRow>[] = [
  { id: 'line', label: t.common.line, value: v => v.line, cls: 'strong' },
  { id: 'brig', label: t.common.brigadeShort, value: v => v.brigade, wide: true },
  { id: 'veh', label: t.common.vehicle, value: v => v.vehicle },
  { id: 'reason', label: t.common.reason, value: v => v.reason, cls: 'reason' },
  { id: 'age', label: t.live.colAge, num: true, value: v => v.ageS, cell: v => age(v.ageS) },
  { id: 'rt', label: t.live.colRtTrip, wide: true, value: v => v.rtTripId, cell: v => v.rtTripId !== undefined && shortTrip(v.rtTripId) },
];

const unmatchedColsDesktop = (dev: boolean): Col<UnmatchedRow>[] => [
  byId(UNMATCHED_COLS, 'line'),
  { ...byId(UNMATCHED_COLS, 'veh'), cell: v => <>{v.vehicle}<div class="muted sub">{t.live.brigadeTip(v.brigade)}</div></> },
  { ...byId(UNMATCHED_COLS, 'reason'), cls: 'main', cell: v => (
    <>{v.reason}{dev && v.rtTripId !== undefined && <div class="muted sub">{t.live.colRtTrip}: {shortTrip(v.rtTripId)}</div>}</>
  ) },
  byId(UNMATCHED_COLS, 'age'),
];

const UNMATCHED_DESKTOP = { dev: unmatchedColsDesktop(true), public: unmatchedColsDesktop(false) };
const UNMATCHED_PUBLIC = UNMATCHED_COLS.filter(c => c.id !== 'rt');

function UnmatchedTable({ dev }: { dev: boolean }) {
  return (
    <DataTable cols={desktop.value ? UNMATCHED_DESKTOP[dev ? 'dev' : 'public'] : dev ? UNMATCHED_COLS : UNMATCHED_PUBLIC} rows={tables.value.unmatched} rowKey={v => v.key}
               onHover={v => { hovered.value = v?.mapKey ?? null; }} isHovered={v => hovered.value === v.mapKey} />
  );
}

/**
 * The forecast shown for a stop: for one ahead the current one; for a passed one the forecast made about 15 minutes
 * before the bus came, with whether the bus came within its range (null without a range).
 */
function shownForecast(s: StopDetail): { f: { at: string; p10: string | null; p90: string | null }; hit: boolean | null } | null {
  const issued = s.issued ?? [];
  if (s.actual && issued.length) {
    const came = minutes(s.actual);
    const f = issued.reduce((a, b) => Math.abs(came - minutes(b.issued) - 15) < Math.abs(came - minutes(a.issued) - 15) ? b : a);
    return { f, hit: forecastHit(f, s.actual) };
  }
  return s.forecast ? { f: s.forecast, hit: null } : null;
}

const HitCell = ({ s }: { s: StopDetail }) => <HitMark hit={shownForecast(s)?.hit ?? null} />;

/** The forecast cell: the arrival time and its range. Hovering lists every forecast kept for the stop. */
function ForecastCell({ s, mark }: { s: StopDetail; mark?: boolean }) {
  const issued = s.issued ?? [];
  const history = issued.length
    ? t.live.forecastIssuedTitle + '\n' + issued.map(f => `${f.issued}: ${range(f)}`).join('\n')
    : undefined;
  const shown = shownForecast(s);
  return shown
    ? <div title={history}><ForecastTime f={shown.f} scheduled={s.scheduled}>{mark && <> <HitMark hit={shown.hit} /></>}</ForecastTime></div>
    : <span class="muted" title={history}>–</span>;
}

function ForecastDelayCell({ s }: { s: StopDetail }) {
  const shown = shownForecast(s);
  return shown ? <DelayPill d={minutesLate(shown.f.at, s.scheduled)} /> : <span class="muted">–</span>;
}

const STOP_COLS: Col<StopDetail>[] = [
  { id: 'seq', label: '#', num: true, value: s => s.seq, wide: true },
  { id: 'name', label: t.live.colStop, value: s => s.name, cls: 'stop-name', cell: s => <>{s.name}{s.request_stop && <span class="muted">{t.live.requestStopShort}</span>}</> },
  { id: 'sched', label: t.common.scheduled, value: s => s.scheduled },
  { id: 'fc', label: t.common.forecast, title: t.common.forecastRangeTitle, wide: true,
    cell: s => <ForecastCell s={s} /> },
  // on phones the forecast has no columns of its own: a stop ahead shows it where the measurement will be
  { id: 'act', label: <>{t.live.colActual}<span class="narrow-only">/<wbr />{t.common.forecast.toLowerCase()}</span></>, value: s => s.actual,
    cell: s => s.actual ? clock(s.actual) : <span class="narrow-only"><ForecastCell s={s} /></span> },
  ...(isDev ? [{ id: 'method', wide: true, label: t.live.colMethod, value: (s: StopDetail) => s.method, cls: 'muted', cell: (s: StopDetail) => s.method ?? '' }] : []),
  { id: 'delay', label: t.common.delay, num: true, value: s => s.delay_min,
    cell: s => s.delay_min != null ? <DelayPill d={s.delay_min} /> : <span class="narrow-only"><ForecastDelayCell s={s} /></span> },
  { id: 'fcdelay', label: t.common.forecastDelay, title: t.common.forecastDelayTitle, num: true, wide: true,
    cell: s => <ForecastDelayCell s={s} /> },
  { id: 'fchit', label: t.common.forecastHit, title: t.common.forecastHitTitle, wide: true, cell: s => <HitCell s={s} /> },
];

const STOP_COLS_DESKTOP: Col<StopDetail>[] = [
  { ...byId(STOP_COLS, 'seq'), wide: false },
  { ...byId(STOP_COLS, 'name'), cls: 'main' },
  byId(STOP_COLS, 'sched'),
  { id: 'act', label: t.live.colActual, value: s => s.actual,
    cell: s => <>{s.actual && clock(s.actual)}{methodNote(s.method) && <div class="muted sub">{s.method}</div>}</> },
  { id: 'fc', label: t.common.forecast, title: t.common.forecastRangeTitle, num: true,
    cell: s => <ForecastCell s={s} mark /> },
  byId(STOP_COLS, 'delay'),
];

/** a stop as the delay chart draws it: the same delay and forecast as the table's columns */
function chartPoint(s: StopDetail): ChartPoint {
  const shown = shownForecast(s);
  const f = shown?.f;
  const late = (hm: string | null | undefined) => (hm ? minutesLate(hm, s.scheduled) : null);
  return {
    seq: s.seq, name: s.name, scheduled: s.scheduled, actual: s.actual && clock(s.actual), delay: s.delay_min,
    lo: late(f?.p10), hi: late(f?.p90), mid: late(f?.at), fc: f ?? null, hit: shown?.hit ?? null,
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
  return viewPath('/autobus?') + new URLSearchParams(date ? { vehicle, date } : { vehicle });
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

/** The bus is silent now, or was earlier on this trip: what is measured has a hole there. */
function SignalNote({ trip }: { trip: TripDetail }) {
  if (!trip.lost_since && !trip.gaps.length) return null;
  return (
    <div class="signal-note">
      {trip.gaps.map(g => <div key={g.from}><span class="no-signal">{t.live.noSignalBetween(g.from, g.to)}</span> <span class="muted">{t.live.noSignalGapHint}</span></div>)}
      {trip.lost_since && <div><span class="no-signal">{t.live.noSignalSince(trip.lost_since)}</span> <span class="muted">{t.live.noSignalNowHint}</span></div>}
    </div>
  );
}

/** the selected trip's stops: timetable, forecast and what was measured */
function TripDetailView({ dev }: { dev: boolean }) {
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
          <div class="muted detail-sub">{d.title} · {t.live.brigadeTip(trip.brigade)} {dev && <> · <span title={trip.trip_id}>{shortTrip(trip.trip_id)}</span></>}
            {dayLink(trip.trip_id) && <> · <a href={dayLink(trip.trip_id)!} title={t.bus.dayLinkTitle}>{t.bus.dayLink}</a></>}</div>
        </div>
        <button class="close" title={t.live.close} onClick={ctl.clearSelection}>✕</button>
      </div>
      <SignalNote trip={trip} />
      <DelaySplit stops={trip.stops} />
      <DelayChart points={trip.stops.map(chartPoint)} />
      <DataTable cols={desktop.value ? STOP_COLS_DESKTOP : STOP_COLS} rows={trip.stops} rowKey={s => String(s.seq)}
                 rowClass={s => (s.seq === lastMeasured ? 'cur' : s.actual ? '' : 'future')} />
    </>
  );
}
