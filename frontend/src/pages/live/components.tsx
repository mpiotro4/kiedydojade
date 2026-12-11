import { useEffect, useRef, useState } from 'preact/hooks';
import { delayVar } from '../../shared/delay';
import { EmptyRow, LiveToggle } from '../../shared/components';
import { fmtDelay, shortTrip } from '../../shared/format';
import { dirVar } from '../../map/busLayer';
import * as ctl from './controller';
import * as playback from './playback';
import {
  allLines, atTime, detail, lineOn, modeLabel, nextPollAt, playing, routes, schedNow, shownLines, source,
  speed, speedIndex, SPEEDS, tables,
} from './state';

/** The map; Leaflet owns its element, the controller draws on it. */
export function MapView() {
  const el = useRef<HTMLDivElement>(null);
  useEffect(() => ctl.init(el.current!), []);
  return <div class="map live-map" ref={el} />;
}

/** "Na żywo" and, while live, whether to show real positions or the timetable's */
export function LiveControls() {
  const live = !atTime.value, sched = schedNow.value;
  return (
    <>
      <LiveToggle on={live} dotOn={live && !sched} onToggle={ctl.toggleLive}
                  dotTitle="czerwona: dane na żywo, szara: wybrana chwila albo rozkład" />
      {live && (
        <span class="seg" title="co pokazać dla chwili obecnej">
          <button class={sched ? '' : 'on'} aria-pressed={!sched} onClick={() => ctl.setSchedNow(false)}>rzeczywiste</button>
          <button class={sched ? 'on' : ''} aria-pressed={sched} onClick={() => ctl.setSchedNow(true)}
                  title="gdzie autobusy powinny być teraz według rozkładu">wg rozkładu</button>
        </span>
      )}
    </>
  );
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
      <span class="muted">linie:</span>
      {lines.map(l => <button key={l} class={shown.has(l) ? 'on' : ''} aria-pressed={shown.has(l)} onClick={() => toggle(l)}>{l}</button>)}
      {lines.length > 1 && (
        <button class="all" onClick={() => ctl.showLines(new Set(all ? [lines[0]] : lines))}>{all ? 'tylko ' + lines[0] : 'wszystkie'}</button>
      )}
    </span>
  );
}

/** countdown to the server's next poll of the city API (the time comes from the server, so clock skew does not matter) */
export function NextPoll() {
  const [, tick] = useState(0);
  useEffect(() => { const id = setInterval(() => tick(n => n + 1), 250); return () => clearInterval(id); }, []);
  const at = nextPollAt.value;
  if (atTime.value || schedNow.value || at == null) return null;
  const left = Math.ceil((at - Date.now()) / 1000);
  return <span class="meta">{left > 0 ? `· następne za ${left} s` : left > -30 ? '· odpytuję…' : '· brak odpytań (poza godzinami zbierania?)'}</span>;
}

const speedLabel = (v: number) => (v === 1 ? 'czas rzeczywisty' : `1 s = ${v < 60 ? v + ' s' : v / 60 + ' min'}`);

/** date and time (Warsaw), ±5 min, playback with its speed, and the data source; the tools only with a chosen time */
export function TimeBar() {
  const at = atTime.value;
  return (
    <span class="timebar">
      <input type="datetime-local" step={60} title="czas Warszawy; puste = na żywo" value={at ?? ''}
             onChange={e => { playback.stop(); ctl.setTime(e.currentTarget.value); }} />
      {at && <>
        <button title="5 minut wcześniej" onClick={() => ctl.shiftTime(-5)}>◀ 5 min</button>
        <button title="5 minut później" onClick={() => ctl.shiftTime(5)}>5 min ▶</button>
        <button class={playing.value ? 'on' : ''} title="płynne odtwarzanie od wybranej chwili"
                onClick={() => (playing.value ? playback.stop() : playback.start())}>{playing.value ? '⏸ stop' : '▶ odtwarzaj'}</button>
        <label title="tempo odtwarzania">tempo{' '}
          <input type="range" min={0} max={SPEEDS.length - 1} step={1} value={speedIndex.value}
                 onInput={e => { speedIndex.value = +e.currentTarget.value; }} />{' '}
          <span class="muted">{speedLabel(speed.value)}</span>
        </label>
        <select title="źródło pozycji" value={source.value} onChange={e => ctl.setSource(e.currentTarget.value as '' | 'schedule')}>
          <option value="">dane: nagrane / rozkład wg czasu</option>
          <option value="schedule">tylko rozkład</option>
        </select>
        <span class="mode">{modeLabel.value}</span>
      </>}
    </span>
  );
}

/** a swatch per shown route direction */
export function RoutesLegend() {
  const shown = routes.value.filter(r => lineOn(r.line));
  return (
    <div class="legend">
      {shown.map(r => <span key={r.line + r.direction_id}><span class="swatch" style={{ background: dirVar(r.direction_id) }} />linia {r.line} → {r.headsign}</span>)}
      {routes.value.length > 0 && !shown.length && <span class="muted">nie wybrano żadnej linii</span>}
      <span class="muted">kliknij autobus, aby pokazać trasę jego kursu z przystankami (nazwa po najechaniu)</span>
    </div>
  );
}

export function BusTable() {
  const rows = tables.value.buses;
  return (
    <div class="scroll"><table>
      <thead><tr><th>Linia</th><th>Kierunek</th><th>Bryg.</th><th>Pojazd</th><th>Ostatni miniony przystanek</th>
        <th>Rozkład</th><th>Rzecz.</th><th>Opóźnienie</th><th>Wiek danych</th><th>Kurs</th><th>GTFS-RT</th></tr></thead>
      <tbody>{rows.length ? rows.map(b => (
        <tr key={b.key} class={'row' + (b.tentative ? ' tent' : '')} title={b.title} onClick={() => ctl.selectRow(b.select)}>
          <td>{b.line}</td><td>{b.direction}</td><td>{b.brigade}</td><td>{b.vehicle ?? '–'}</td>
          <td>{b.lastStop || <span class="muted">{b.lastStopNote}</span>}</td>
          <td>{b.scheduled ?? ''}</td>
          <td>{b.actual ?? ''} {b.method && <span class="muted">{b.method}</span>}</td>
          <td class="delay" style={{ color: delayVar(b.delay) }}>{fmtDelay(b.delay)}{' '}
            {!b.lastStop && b.delay != null && b.delayNote && <span class="muted">{b.delayNote}</span>}</td>
          <td>{b.ageS != null && `${b.ageS} s`}</td>
          <td>{shortTrip(b.tripId)}</td>
          <td>{b.rt && (b.rt.agrees == null ? <span class="muted">brak</span> : b.rt.agrees ? '✓' : '✗ ' + shortTrip(b.rt.tripId))}</td>
        </tr>
      )) : <EmptyRow cols={11}>brak pojazdów</EmptyRow>}</tbody>
    </table></div>
  );
}

export function UnmatchedTable() {
  const rows = tables.value.unmatched;
  return (
    <div class="scroll"><table>
      <thead><tr><th>Linia</th><th>Bryg.</th><th>Pojazd</th><th>Powód</th><th>Wiek danych</th><th>GTFS-RT kurs</th></tr></thead>
      <tbody>{rows.length ? rows.map(v => (
        <tr key={v.key}><td>{v.line}</td><td>{v.brigade}</td><td>{v.vehicle}</td><td>{v.reason}</td>
          <td>{v.ageS != null && `${v.ageS} s`}</td><td>{v.rtTripId !== undefined && shortTrip(v.rtTripId)}</td></tr>
      )) : <EmptyRow cols={6}>brak</EmptyRow>}</tbody>
    </table></div>
  );
}

/** the selected trip's stops: timetable, forecast and what was measured */
export function TripDetailView() {
  const d = detail.value;
  if (!d) return null;
  if ('message' in d) return <div class="detail"><p class="muted">{d.message}</p></div>;
  const t = d.trip;
  return (
    <div class="detail">
      <h2>{d.title} · bryg. {t.brigade} → {t.direction} <span class="muted">({t.trip_id})</span>{' '}
        <a href="#" onClick={e => { e.preventDefault(); ctl.clearSelection(); }}>zamknij</a></h2>
      <div class="scroll"><table>
        <thead><tr><th>#</th><th>Przystanek</th><th>Rozkład</th><th title="przewidywana godzina; modelu prognozy jeszcze nie ma">Prognoza</th>
          <th>Rzecz.</th><th>Metoda</th><th>Opóźnienie</th></tr></thead>
        <tbody>{t.stops.map(s => (
          <tr key={s.seq}>
            <td>{s.seq}</td><td>{s.name}{s.request_stop && <span class="muted"> (n/ż)</span>}</td>
            <td>{s.scheduled}</td>
            <td>{s.forecast ? <>{s.forecast.at} <span class="muted">({s.forecast.p10 ?? '?'}–{s.forecast.p90 ?? '?'})</span></> : <span class="muted">–</span>}</td>
            <td>{s.actual ?? ''}</td><td class="muted">{s.method ?? ''}</td>
            <td class="delay" style={{ color: s.delay_min == null ? 'inherit' : delayVar(s.delay_min) }}>{s.delay_min == null ? '' : fmtDelay(s.delay_min)}</td>
          </tr>
        ))}</tbody>
      </table></div>
    </div>
  );
}

