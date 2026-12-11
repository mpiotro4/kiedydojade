import { useEffect, useRef, useState } from 'preact/hooks';
import { delayVar } from '../../shared/delay';
import { DelayPill, Dot, LiveToggle, StatusItem } from '../../shared/components';
import { DataTable, type Col } from '../../shared/table';
import { plural, shortTrip } from '../../shared/format';
import type { StopDetail } from '../../shared/types';
import { dirVar } from '../../map/busLayer';
import * as ctl from './controller';
import * as playback from './playback';
import {
  allLines, atTime, detail, error, hovered, lineOn, meta, modeLabel, nextPollAt, note, panelTab, playing, routes, schedNow,
  selection, shownLines, source, speed, speedIndex, SPEEDS, tables, type BusRow, type PanelTab, type UnmatchedRow,
} from './state';

// ---------------------------------------------------------------- the map and what floats on it

/** The map with its legend and the time bar on top; Leaflet owns the inner element, the controller draws on it. */
export function MapView() {
  const el = useRef<HTMLDivElement>(null);
  useEffect(() => ctl.init(el.current!), []);
  return (
    <section class="map-wrap" aria-label="mapa">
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
  const shown = routes.value.filter(r => lineOn(r.line));
  const delays: [number | null, string][] = [[-1, 'przed czasem ≥1'], [0, 'na czas <1'], [1, '1–3'], [3, '3–6'], [6, '>6 min']];
  return (
    <details class="map-overlay legend-box" open={legendOpen}
             onToggle={e => { legendOpen = e.currentTarget.open; localStorage.setItem(LEGEND_KEY, legendOpen ? '1' : ''); }}>
      <summary>Legenda</summary>
      <div class="legend-section">
        {shown.map(r => (
          <div key={r.line + r.direction_id}><span class="swatch" style={{ background: dirVar(r.direction_id) }} />{r.line} → {r.headsign}</div>
        ))}
        {routes.value.length > 0 && !shown.length && <div class="muted">nie wybrano żadnej linii</div>}
      </div>
      <div class="legend-section legend-delays">
        {delays.map(([d, label]) => <span key={label}><Dot color={delayVar(d)} />{label}</span>)}
      </div>
      <div class="legend-section legend-symbols">
        <div><Sym kind="delay" /> liczba = opóźnienie w min, strzałka = kierunek jazdy</div>
        <div><Sym kind="tentative" /> kierunek niepotwierdzony</div>
        <div><Sym kind="planned" /> pozycja z rozkładu (numer linii)</div>
        <div><Sym kind="unmatched" /> niedopasowany do kursu</div>
      </div>
      <div class="muted legend-hint">kliknij autobus, aby pokazać trasę kursu z przystankami</div>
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

const speedLabel = (v: number) => (v === 1 ? 'czas rzeczywisty' : `1 s = ${v < 60 ? v + ' s' : v / 60 + ' min'}`);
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
        <label class="muted" title="czas Warszawy">chwila:{' '}
          <input type="datetime-local" step={60} value="" onChange={e => pick(e.currentTarget.value)} />
        </label>
        <button onClick={() => playback.start()} title="odtwórz ostatnią godzinę">▶ odtwórz ostatnią godzinę</button>
      </div>
    );
  }

  const minute = drag ?? minutesOf(at);
  return (
    <div class="map-overlay timebar">
      <div class="tb-row">
        <button title="5 minut wcześniej" onClick={() => ctl.shiftTime(-5)}>◀ 5</button>
        <button class={'play' + (playing.value ? ' on' : '')} title="płynne odtwarzanie od wybranej chwili"
                onClick={() => (playing.value ? playback.stop() : playback.start())}>{playing.value ? '⏸' : '▶'}</button>
        <button title="5 minut później" onClick={() => ctl.shiftTime(5)}>5 ▶</button>
        <span class="tb-time">{hhmm(minute)}</span>
        <input class="scrub" type="range" min={0} max={1439} step={1} value={minute} aria-label="godzina wybranego dnia"
               onInput={e => setDrag(+e.currentTarget.value)}
               onChange={e => { setDrag(null); pick(at.slice(0, 11) + hhmm(+e.currentTarget.value)); }} />
        <input type="datetime-local" step={60} title="czas Warszawy" value={at} onChange={e => pick(e.currentTarget.value)} />
      </div>
      <div class="tb-row tb-sub">
        <label title="tempo odtwarzania">tempo{' '}
          <input type="range" min={0} max={SPEEDS.length - 1} step={1} value={speedIndex.value}
                 onInput={e => { speedIndex.value = +e.currentTarget.value; }} />{' '}
          <span class="muted">{speedLabel(speed.value)}</span>
        </label>
        <select title="źródło pozycji" value={source.value} onChange={e => ctl.setSource(e.currentTarget.value as '' | 'schedule')}>
          <option value="">nagrane (przeszłość) / rozkład (przyszłość)</option>
          <option value="schedule">tylko rozkład</option>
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
                  dotTitle="czerwona: dane na żywo, szara: wybrana chwila albo rozkład" />
      {live && (
        <span class="seg" title="co pokazać dla chwili obecnej">
          <button class={sched ? '' : 'on'} aria-pressed={!sched} onClick={() => ctl.setSchedNow(false)}>rzeczywiste</button>
          <button class={sched ? 'on' : ''} aria-pressed={sched} onClick={() => ctl.setSchedNow(true)}
                  title="gdzie autobusy powinny być teraz według rozkładu">wg rozkładu</button>
        </span>
      )}
    </span>
  );
}

/** everything the strip says about the data: last poll, next poll, counts, errors and notes */
export function Status() {
  const t = tables.value, n = t.buses.length, u = t.unmatched.length;
  return (
    <>
      <LiveControls />
      {!atTime.value && meta.value && <StatusItem>{meta.value}</StatusItem>}
      <NextPoll />
      <StatusItem>{n} {plural(n, 'pojazd', 'pojazdy', 'pojazdów')}</StatusItem>
      <StatusItem level={u ? 'warn' : undefined}>{u} {plural(u, 'niedopasowany', 'niedopasowane', 'niedopasowanych')}</StatusItem>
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
  return left > 0 ? <StatusItem level="ok">następne za {left} s</StatusItem>
    : left > -30 ? <StatusItem>odpytuję…</StatusItem>
    : <StatusItem level="warn" title="serwer nie odpytał API od ponad 30 s">brak odpytań (poza godzinami zbierania?)</StatusItem>;
}

/** one toggle per collected line, plus all / only the first */
export function LinePicker() {
  const lines = allLines.value, shown = shownLines.value;
  if (!lines.length || !shown) return null;
  const all = lines.length > 1 && lines.every(l => shown.has(l));
  const toggle = (l: string) => {
    const next = new Set(shown);
    if (next.has(l)) next.delete(l); else next.add(l);
    ctl.showLines(next);
  };
  return (
    <span class="linepick" title="które linie pokazać na mapie i w tabelach (zapamiętywane w tej przeglądarce)">
      {lines.map(l => <button key={l} class={shown.has(l) ? 'on' : ''} aria-pressed={shown.has(l)} onClick={() => toggle(l)}>{l}</button>)}
      {lines.length > 1 && (
        <button class="all" onClick={() => ctl.showLines(new Set(all ? [lines[0]] : lines))}>{all ? 'tylko ' + lines[0] : 'wszystkie'}</button>
      )}
    </span>
  );
}

// ---------------------------------------------------------------- the side panel

const PANEL_KEY = 'kiedy.panelWidth';

/** The tables beside the map, in tabs; its left edge can be dragged to make it wider. */
export function SidePanel() {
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

  const t = tables.value, tab = panelTab.value;
  const tabs: [PanelTab, string, number | null][] = [
    ['buses', 'Pojazdy', t.buses.length], ['unmatched', 'Niedopasowane', t.unmatched.length], ['detail', 'Szczegóły kursu', null],
  ];
  return (
    <aside class="side-panel" ref={ref}>
      <div class="resize-handle" title="przeciągnij, aby zmienić szerokość" onPointerDown={startResize} />
      <nav class="tabs" role="tablist">
        {tabs.map(([id, label, count]) => (
          <button key={id} role="tab" aria-selected={tab === id} class={tab === id ? 'on' : ''} onClick={() => { panelTab.value = id; }}>
            {label}{count != null && <span class="count">{count}</span>}
            {id === 'detail' && selection.value && <span class="sel-dot" title="wybrany kurs" />}
          </button>
        ))}
      </nav>
      <div class="panel-body">
        {tab === 'buses' ? <BusTable /> : tab === 'unmatched' ? <UnmatchedTable /> : <TripDetailView />}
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
  { id: 'line', label: 'Linia', value: b => b.line, cls: 'strong' },
  { id: 'dir', label: 'Kierunek', value: b => b.direction, cls: 'ellip' },
  { id: 'brig', label: 'Bryg.', title: 'brygada', value: b => b.brigade },
  { id: 'veh', label: 'Pojazd', value: b => b.vehicle, cell: b => b.vehicle ?? '–' },
  { id: 'delay', label: 'Opóźnienie', num: true, value: b => b.delay,
    cell: b => <><DelayPill d={b.delay} />{!b.lastStop && b.delay != null && b.delayNote && <div class="muted sub">{b.delayNote}</div>}</> },
  { id: 'stop', label: 'Ostatni miniony przystanek', value: b => b.lastStop, cls: 'ellip',
    cell: b => b.lastStop || <span class="muted">{b.lastStopNote}</span> },
  { id: 'sched', label: 'Rozkład', value: b => b.scheduled, cell: b => b.scheduled ?? '' },
  { id: 'act', label: 'Rzecz.', value: b => b.actual, cell: b => <>{b.actual ?? ''} {b.method && <span class="muted">{b.method}</span>}</> },
  { id: 'age', label: 'Wiek', title: 'wiek danych GPS', num: true, value: b => b.ageS, cell: b => age(b.ageS) },
  { id: 'trip', label: 'Kurs', value: b => b.tripId, cell: b => shortTrip(b.tripId) },
  { id: 'rt', label: 'GTFS-RT', title: 'czy kurs z GTFS-RT zgadza się z naszym dopasowaniem',
    value: b => (b.rt ? (b.rt.agrees == null ? 2 : b.rt.agrees ? 0 : 1) : null),
    cell: b => b.rt && (b.rt.agrees == null ? <span class="muted">brak</span>
      : b.rt.agrees ? <span class="good">✓</span> : <span class="bad">✗ {shortTrip(b.rt.tripId)}</span>) },
];

function BusTable() {
  return (
    <DataTable cols={BUS_COLS} rows={tables.value.buses} rowKey={b => b.key} empty="brak pojazdów"
               rowTitle={b => b.title} rowClass={b => (b.tentative ? 'tent' : '') + (isSelectedRow(b) ? ' sel' : '')}
               onRow={b => ctl.selectRow(b.select)}
               onHover={b => { hovered.value = b?.mapKey ?? null; }} isHovered={b => hovered.value === b.mapKey} />
  );
}

const UNMATCHED_COLS: Col<UnmatchedRow>[] = [
  { id: 'line', label: 'Linia', value: v => v.line, cls: 'strong' },
  { id: 'brig', label: 'Bryg.', value: v => v.brigade },
  { id: 'veh', label: 'Pojazd', value: v => v.vehicle },
  { id: 'reason', label: 'Powód', value: v => v.reason },
  { id: 'age', label: 'Wiek', num: true, value: v => v.ageS, cell: v => age(v.ageS) },
  { id: 'rt', label: 'GTFS-RT kurs', value: v => v.rtTripId, cell: v => v.rtTripId !== undefined && shortTrip(v.rtTripId) },
];

function UnmatchedTable() {
  return (
    <DataTable cols={UNMATCHED_COLS} rows={tables.value.unmatched} rowKey={v => v.key}
               onHover={v => { hovered.value = v?.mapKey ?? null; }} isHovered={v => hovered.value === v.mapKey} />
  );
}

const STOP_COLS: Col<StopDetail>[] = [
  { id: 'seq', label: '#', num: true, value: s => s.seq },
  { id: 'name', label: 'Przystanek', value: s => s.name, cell: s => <>{s.name}{s.request_stop && <span class="muted"> (n/ż)</span>}</> },
  { id: 'sched', label: 'Rozkład', value: s => s.scheduled },
  { id: 'fc', label: 'Prognoza', title: 'przewidywana godzina; modelu prognozy jeszcze nie ma',
    cell: s => (s.forecast ? <>{s.forecast.at} <span class="muted">({s.forecast.p10 ?? '?'}–{s.forecast.p90 ?? '?'})</span></> : <span class="muted">–</span>) },
  { id: 'act', label: 'Rzecz.', value: s => s.actual, cell: s => s.actual ?? '' },
  { id: 'method', label: 'Metoda', value: s => s.method, cls: 'muted', cell: s => s.method ?? '' },
  { id: 'delay', label: 'Opóźnienie', num: true, value: s => s.delay_min, cell: s => <DelayPill d={s.delay_min} empty="" /> },
];

/** the selected trip's stops: timetable, forecast and what was measured */
function TripDetailView() {
  const d = detail.value;
  if (!d) {
    return <p class="panel-hint muted">{selection.value ? 'wczytywanie…'
      : 'Kliknij autobus na mapie albo wiersz w tabeli pojazdów, aby zobaczyć jego kurs: przystanki, rozkład, pomiary i opóźnienia.'}</p>;
  }
  if ('message' in d) return <p class="panel-hint muted">{d.message}</p>;
  const t = d.trip;
  const lastMeasured = t.stops.reduce((m, s) => (s.actual ? s.seq : m), -1);
  return (
    <>
      <div class="detail-head">
        <div>
          <div class="detail-title"><span class="line-badge">{t.line}</span> → {t.direction}</div>
          <div class="muted detail-sub">{d.title} · bryg. {t.brigade} · <span title={t.trip_id}>{shortTrip(t.trip_id)}</span></div>
        </div>
        <button class="close" title="zamknij" onClick={ctl.clearSelection}>✕</button>
      </div>
      <DataTable cols={STOP_COLS} rows={t.stops} rowKey={s => String(s.seq)}
                 rowClass={s => (s.seq === lastMeasured ? 'cur' : s.actual ? '' : 'future')} />
    </>
  );
}
