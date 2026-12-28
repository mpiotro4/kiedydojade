import * as L from 'leaflet';
import { effect } from '@preact/signals';
import { apiFetch, getJson, query } from '../../shared/api';
import { cssVar, delayVarName } from '../../shared/delay';
import { clock } from '../../shared/components';
import { esc, fmtDelay, localInput, warsaw } from '../../shared/format';
import { t } from '../../shared/i18n';
import { withLoading } from '../../shared/loading';
import type { AtBus, AtSnapshot, LiveSnapshot, MatchedVehicle, Route, TripDetail, UnmatchedVehicle } from '../../shared/types';
import { BusLayer, type MapBus } from '../../map/busLayer';
import { createMap } from '../../map/map';
import * as playback from './playback';
import {
  allLines, atTime, detail, error, hovered, lineOn, MAX_ROUTE_LINES, meta, modeLabel, nextPollAt, note, offline, panelTab, playing,
  routes, schedNow, selection, sheet, shownLines, source, tables, type BusRow, type Selection, type UnmatchedRow,
} from './state';

// The live page's behaviour: what to fetch for the chosen view, and drawing it on the map. Components call the
// exported actions; tables and texts reach them through the signals in state.ts.

/** the layout with the panel as a sheet over the map; the same width as in live.css */
const NARROW = '(max-width: 900px)';

let map: L.Map, routeLayer: L.LayerGroup, selLayer: L.LayerGroup, buses: BusLayer;
let fitted = false;            // the map is placed once, when the chosen lines are known
let routesFaded = false;       // a selected trip hides the other routes
let detailLine: string | null = null;   // the line of the trip in the detail table
let shownTrip: TripDetail | null = null;
let detailAt = 0, loadSeq = 0;
let fitRoute = false;          // a bus was just chosen: fit the map to its trip once it is here

/** what was fetched last, so a change of lines or selection redraws without fetching again */
let picture: { kind: 'live'; snap: LiveSnapshot } | { kind: 'at'; buses: AtBus[] } | null = null;

/** where a stored trip is asked for; the public page may use only the public one (forecasts for recent days only) */
let tripUrl = '/api/dev/trip';

export function init(el: HTMLElement, trips = tripUrl) {
  tripUrl = trips;
  map = createMap(el);
  map.createPane('stops').style.zIndex = '450';   // above route lines, below buses
  routeLayer = L.layerGroup().addTo(map);          // all routes, faint: context only
  selLayer = L.layerGroup().addTo(map);            // the selected bus's trip: route and stops
  buses = new BusLayer(map, key => { hovered.value = key; });
  effect(() => buses.highlight(hovered.value));    // a table row under the pointer marks its bus
  effect(() => { void panelTab.value; hovered.value = null; });   // a row that goes away gets no mouseleave
  new ResizeObserver(() => map.invalidateSize()).observe(el);   // the panel can be resized
  map.on('click', () => { if (selection.value) clearSelection(); });
  // the icons follow the theme by themselves; Leaflet's vector layers take resolved colours and are redrawn
  matchMedia('(prefers-color-scheme: dark)').addEventListener('change', () => { drawRoutes(); buses.restyle(); if (shownTrip) drawSelectedRoute(shownTrip); });
  refresh();
  setInterval(refresh, 10000);
}

// ---- routes ----

/** the middle of Warsaw: the view when there are too many lines to fit the map to their routes.
 *  Close enough for the buses' numbers to be readable: with the whole city in view all lines cover the map */
const CITY: L.LatLngTuple = [52.23, 21.01];

const dirColor = (directionId: string) => cssVar(Number(directionId) % 2 ? '--dir1' : '--dir0');

/** fetched routes by line, so choosing a line again does not ask the server */
const routeCache = new Map<string, Route[]>();
let routesRetry: ReturnType<typeof setTimeout> | undefined, retryMs = 3000;

/** the chosen lines in the configured order; none until the server has told which lines there are */
const chosenLines = () => (shownLines.value ? allLines.value.filter(lineOn) : []);

/**
 * Fetches the routes of the chosen lines that are not here yet, then draws them. With more than MAX_ROUTE_LINES
 * chosen no routes are drawn: all of them together are too much for the browser. The buses are shown anyway.
 */
async function loadRoutes() {
  clearTimeout(routesRetry);
  const chosen = chosenLines();
  if (chosen.length > MAX_ROUTE_LINES && !fitted) { map.setView(CITY, matchMedia(NARROW).matches ? 13 : 12); fitted = true; }
  const missing = chosen.length > MAX_ROUTE_LINES ? [] : chosen.filter(l => !routeCache.has(l));
  drawRoutes();                              // what is here already, without waiting for the rest
  if (!missing.length) return;
  let data: Route[] = [];
  try { data = (await getJson<{ routes: Route[] }>('/api/routes?' + query({ lines: missing.join(',') }))).routes; } catch { /* retried below */ }
  // nothing came: the timetable is still loading, the request failed, or these lines have no trips today
  if (!data.length) { routesRetry = setTimeout(loadRoutes, retryMs); retryMs = Math.min(retryMs * 2, 60000); return; }
  retryMs = 3000;
  for (const l of missing) routeCache.set(l, data.filter(r => r.line === l));
  drawRoutes();
}

/** the routes of the chosen lines, faint: each direction's main shape and its variants as one line, so where
 *  they overlap it is not drawn darker; the map is fitted to the main shapes only */
function drawRoutes() {
  const chosen = chosenLines();
  routes.value = chosen.length > MAX_ROUTE_LINES ? [] : chosen.flatMap(l => routeCache.get(l) ?? []);
  routeLayer.clearLayers();
  const bounds = L.latLngBounds([]);
  for (const r of routes.value) {
    routeLayer.addLayer(L.polyline([r.points, ...(r.variants ?? [])], { color: dirColor(r.direction_id), weight: 3, opacity: routesFaded ? 0 : .35, interactive: false }));
    bounds.extend(r.points);
  }
  // only once all chosen lines are here, so the map is not fitted to a part of them
  if (!fitted && chosen.every(l => routeCache.has(l)) && bounds.isValid()) { map.fitBounds(bounds, { padding: [40, 40] }); fitted = true; }
}

function fadeRoutes(faded: boolean) {
  routesFaded = faded;
  routeLayer.eachLayer(l => (l as L.Polyline).setStyle({ opacity: faded ? 0 : .35 }));
}

/** Only the selected bus's trip is drawn bold, with its stops; the other routes are hidden. */
function drawSelectedRoute(d: TripDetail) {
  selLayer.clearLayers();
  fadeRoutes(true);
  if (!d.points.length) return;
  const c = dirColor(d.direction_id);
  selLayer.addLayer(L.polyline(d.points, { color: '#fff', weight: 12, opacity: .9, interactive: false }));
  selLayer.addLayer(L.polyline(d.points, { color: c, weight: 7, opacity: .95, lineJoin: 'round', interactive: false }));
  for (const s of d.stops) {
    const passed = s.delay_min != null;
    selLayer.addLayer(L.circleMarker([s.lat, s.lon], {
      pane: 'stops', radius: 4.5, color: c, weight: 2, fillOpacity: 1,
      fillColor: passed ? cssVar(delayVarName(s.delay_min)) : '#fff',
    })
      .bindTooltip(`<b>${esc(s.name)}</b>${s.request_stop ? ` <span class="muted">${t.live.requestStop}</span>` : ''}<br>`
        + t.live.stopTip(s.scheduled) + (passed ? t.live.departedTip(s.actual && clock(s.actual), fmtDelay(s.delay_min)) : ''), { direction: 'top', offset: [0, -4] })
      .on('click', L.DomEvent.stopPropagation));   // clicking a stop keeps the selection
  }
}

// ---- lines: which of the collected lines are drawn (map, tables) ----

/** lines: in the configured order; the page always opens with all of them shown, the choice is not remembered */
function setLines(lines: string[]) {
  if (!lines?.length || String(lines) === String(allLines.value)) return;
  allLines.value = lines;
  shownLines.value = new Set(lines);
  loadRoutes();
}

export function showLines(lines: Set<string>) {
  shownLines.value = lines;
  loadRoutes();
  if (selection.value && detailLine != null && !lineOn(detailLine)) { clearSelection(); return; }
  if (playing.value) { playback.redrawTable(); return; }   // the next animation frame redraws the map
  render();
}

// ---- turning data into map buses and table rows ----

const unmatchedTip = (x: { line: string; brigade: string; vehicle: string | null }, reason?: string) =>
  `${esc(x.line)} ${t.live.brigadeTip(esc(x.brigade))} (${esc(x.vehicle)}): ${t.live.unmatched}${reason ? ' – ' + esc(reason) : ''}`;

const enRouteSince = (v: MatchedVehicle) => (v.en_route_whole ? t.live.sinceDeparture : t.live.sinceStop(v.en_route_from ?? ''));

function liveBus(v: MatchedVehicle): MapBus {
  const sel = selection.value;
  return {
    key: v.vehicle, kind: 'delay', lat: v.lat, lon: v.lon, line: v.line, delay_min: v.delay_min,
    lost: v.lost_since != null, tentative: v.status === 'tentative', bearing: v.bearing, direction_id: v.direction_id,
    selected: sel?.kind === 'vehicle' && sel.id === v.vehicle,
    tooltip: () => `${esc(v.line)} → ${esc(v.direction)} · ${t.live.brigadeTip(esc(v.brigade))} · ${esc(v.vehicle)}<br>`
      + (v.lost_since ? `<b>${t.live.noSignalSince(v.lost_since)}</b><br>` : '')
      + `${t.live.vsTimetable}: ${fmtDelay(v.delay_min)} · ${esc(v.last_stop || v.delay_note)}`
      + (v.en_route_min == null ? '' : `<br>${t.live.enRoute}: ${fmtDelay(v.en_route_min)} · ${esc(enRouteSince(v))}`),
    onClick: () => selectVehicle(v.vehicle),
  };
}

const liveUnmatchedBus = (v: UnmatchedVehicle): MapBus => ({
  key: v.vehicle, kind: 'unmatched', lat: v.lat, lon: v.lon, line: v.line, tooltip: () => unmatchedTip(v, v.reason),
});

/** a bus at a chosen moment or in a playback frame; lat/lon may be moved between frames by the caller */
export function atBus(b: AtBus): MapBus {
  const key = b.vehicle ?? b.trip_id ?? '';
  if (b.status === 'unmatched') return { key, kind: 'unmatched', lat: b.lat, lon: b.lon, line: b.line, tooltip: () => unmatchedTip(b) };
  const sel = selection.value, planned = b.status === 'scheduled';
  return {
    key, kind: planned ? 'planned' : 'delay', lat: b.lat, lon: b.lon, line: b.line, delay_min: b.delay_min,
    tentative: b.status === 'tentative', bearing: b.bearing, direction_id: b.direction_id,
    selected: sel?.kind === 'trip' && b.trip_id != null && sel.id === b.trip_id,
    tooltip: () => `${esc(b.line)} → ${esc(b.direction)} · ${t.live.brigadeTip(esc(b.brigade))}${b.vehicle ? ' · ' + esc(b.vehicle) : ''}<br>`
      + (planned ? t.live.afterDeparture(esc(b.last_stop), b.last_stop_scheduled)
                 : `${fmtDelay(b.delay_min)}${b.last_stop ? ' · ' + esc(b.last_stop) : ''}`),
    onClick: () => selectTrip(b.trip_id),
  };
}

const liveRow = (v: MatchedVehicle): BusRow => ({
  key: v.vehicle, mapKey: v.vehicle, select: { kind: 'vehicle', id: v.vehicle }, tentative: v.status === 'tentative', title: v.note,
  line: v.line, direction: v.direction, brigade: v.brigade, vehicle: v.vehicle,
  lastStop: v.last_stop, lastStopNote: v.delay_note, scheduled: v.last_stop_scheduled, actual: v.last_stop_actual,
  method: v.last_stop_method, delay: v.delay_min, delayNote: v.delay_note,
  enRoute: v.en_route_min, enRouteTitle: v.en_route_min == null ? undefined : enRouteSince(v),
  enRouteFrom: v.en_route_whole ? null : v.en_route_from, lostSince: v.lost_since, ageS: v.age_s, tripId: v.trip_id,
  rt: { agrees: v.rt_agrees, tripId: v.rt_trip_id },
});

const atRow = (b: AtBus): BusRow => ({
  key: (b.vehicle ?? '') + '|' + (b.trip_id ?? ''), mapKey: b.vehicle ?? b.trip_id ?? '', select: b.trip_id ? { kind: 'trip', id: b.trip_id } : null,
  tentative: b.status === 'tentative', line: b.line, direction: b.direction, brigade: b.brigade, vehicle: b.vehicle,
  lastStop: b.last_stop, scheduled: b.last_stop_scheduled, actual: b.last_stop_actual, delay: b.delay_min, tripId: b.trip_id,
});

/** the tables for a chosen moment or a playback frame */
export function showAtTables(list: AtBus[]) {
  list = list.filter(b => lineOn(b.line));
  tables.value = {
    buses: list.filter(b => b.status !== 'unmatched').map(atRow),
    unmatched: list.filter(b => b.status === 'unmatched')
      .map((b): UnmatchedRow => ({ key: b.vehicle ?? '', mapKey: b.vehicle ?? b.trip_id ?? '', line: b.line, brigade: b.brigade, vehicle: b.vehicle, reason: t.live.unmatched })),
  };
}

/** draws the last fetched picture with the current lines and selection (not during a playback: it draws itself) */
function render() {
  if (!picture || playing.value) return;
  if (picture.kind === 'live') {
    const s = picture.snap;
    const vehicles = s.vehicles.filter(v => lineOn(v.line)), unmatched = s.unmatched.filter(v => lineOn(v.line));
    buses.show([...unmatched.map(liveUnmatchedBus), ...vehicles.map(liveBus)]);
    tables.value = {
      buses: vehicles.map(liveRow),
      unmatched: unmatched.map(v => ({ key: v.vehicle, mapKey: v.vehicle, line: v.line, brigade: v.brigade, vehicle: v.vehicle, reason: v.reason, ageS: v.age_s, rtTripId: v.rt_trip_id })),
    };
  } else {
    buses.show(picture.buses.filter(b => lineOn(b.line)).map(atBus));
    showAtTables(picture.buses);
  }
}

export const showBuses = (list: MapBus[]) => buses.show(list);
export const clearBuses = () => buses.clear();

// ---- fetching the chosen view ----

export async function refresh() {
  if (atTime.value) { if (!playing.value) await loadAt(); return; }
  if (schedNow.value) { await loadAt(true); return; }
  try {
    const s = await getJson<LiveSnapshot>('/api/live');
    if (atTime.value || schedNow.value) return;          // the view was switched meanwhile
    setLines(s.lines);
    nextPollAt.value = s.next_poll_in_s == null ? null : Date.now() + s.next_poll_in_s * 1000;
    if (s.offline !== offline.value) {
      offline.value = s.offline;
      if (selection.value) clearSelection();             // a vehicle (real) and a trip (timetable) are chosen differently
      note.value = '';
    }
    if (offline.value) { await loadAt(true); return; }
    meta.value = t.live.lastPoll(s.last_poll ? clock(s.last_poll) : '–');
    error.value = '';
    picture = { kind: 'live', snap: s };
    render();
    const sel = selection.value;
    if (sel?.kind === 'vehicle') showVehicleDetail(sel.id, true);
  } catch (e) {
    error.value = t.common.loadError(e);
  }
}

/**
 * A chosen moment: stored positions (past) or the timetable's plan (future).
 * now = true: the timetable's positions for this very moment, in the live view (no date chosen).
 */
export async function loadAt(now = false) {
  const seq = ++loadSeq, when = now ? new Date().toISOString() : atTime.value;
  if (!when) return;
  const stale = () => seq !== loadSeq || playing.value || (now ? !!atTime.value || !(schedNow.value || offline.value) : when !== atTime.value);
  try {
    const s = await getJson<AtSnapshot>('/api/at?' + query({ time: when, source: now ? 'schedule' : source.value }));
    if (stale()) return;                                  // a newer request, or the view was switched meanwhile
    modeLabel.value = (s.mode === 'schedule' ? t.live.modeSchedule : t.live.modeRecorded) + s.at;
    if (now) meta.value = offline.value ? '' : t.live.schedNowMeta(s.at.slice(11, 16));   // offline: the note says it
    note.value = now && offline.value ? t.live.offline : s.note;
    error.value = '';
    picture = { kind: 'at', buses: s.buses };
    render();
    showTripDetail(true);
  } catch (e) {
    error.value = t.common.loadError(e);
  }
}

// ---- selection: a vehicle (live) or a trip (chosen moment, timetable), its stops on the map and in a table ----

const isSelected = (kind: Selection['kind'], id: string) => selection.value?.kind === kind && selection.value.id === id;

export function selectRow(sel: Selection | null) {
  if (sel?.kind === 'vehicle') selectVehicle(sel.id); else if (sel) selectTrip(sel.id);
  if (sel && matchMedia(NARROW).matches) showOnMap(sel);
}

/** the map is small on a phone: a bus chosen in the table is brought into view */
function showOnMap(sel: Selection) {
  const list: { vehicle: string | null; trip_id: string | null; lat: number; lon: number }[] =
    picture?.kind === 'live' ? picture.snap.vehicles : picture?.buses ?? [];
  const b = list.find(x => (sel.kind === 'vehicle' ? x.vehicle : x.trip_id) === sel.id);
  if (b && !map.getBounds().pad(-0.1).contains([b.lat, b.lon])) map.panTo([b.lat, b.lon]);
}

function selectVehicle(vehicle: string) {
  if (atTime.value) return;                // the vehicle detail is live-only
  selection.value = { kind: 'vehicle', id: vehicle };
  panelTab.value = 'detail';
  sheet.value = 'half';                    // on a phone: the stops below, the route on the map above
  fitRoute = true;
  showVehicleDetail(vehicle);
  render();                                // the selection ring
}

function selectTrip(tripId: string | null) {
  if (!tripId) return;
  selection.value = { kind: 'trip', id: tripId };
  panelTab.value = 'detail';
  sheet.value = 'half';                    // on a phone: the stops below, the route on the map above
  fitRoute = true;
  showTripDetail(true, true);
  render();                                // a playback redraws by itself
}

/** a vehicle's or trip's detail, null when there is none; `clicked`: show the loading indicator, the user waits */
function fetchDetail(url: string, clicked: boolean): Promise<TripDetail | null> {
  const get = async () => {
    const r = await apiFetch(url);
    return r.ok ? await r.json() as TripDetail : null;
  };
  return clicked ? withLoading(url, get, true) : get();
}

async function showVehicleDetail(vehicle: string, quiet = false) {
  const d = await fetchDetail('/api/vehicle/' + encodeURIComponent(vehicle), !quiet);
  if (!isSelected('vehicle', vehicle)) return;      // selection changed while loading
  if (!d) {
    selLayer.clearLayers(); shownTrip = null;
    fadeRoutes(false);
    if (!quiet) detail.value = { message: t.live.notMatched };
    return;
  }
  showDetail(d, t.live.vehicleTitle(vehicle));
}

/** the moment whose measurements the trip detail shows */
const tripMoment = () => playing.value ? new Date(playback.simTime() * 1000).toISOString() : atTime.value || new Date().toISOString();

/** force = false: during playback, refresh a few times a second at most */
export async function showTripDetail(force: boolean, clicked = false) {
  const sel = selection.value, now = Date.now();
  if (sel?.kind !== 'trip' || (!force && now - detailAt < 2000)) return;
  detailAt = now;
  const d = await fetchDetail(tripUrl + '?' + query({ trip_id: sel.id, time: tripMoment() }), clicked);
  if (!isSelected('trip', sel.id)) return;
  if (!d) {
    detail.value = { message: t.live.tripNotStored };
    selLayer.clearLayers(); shownTrip = null;
    fadeRoutes(false);
    return;
  }
  showDetail(d, t.live.tripTitle);
}

function showDetail(d: TripDetail, title: string) {
  detailLine = d.line;
  shownTrip = d;
  drawSelectedRoute(d);
  detail.value = { title, trip: d };
  // only on the click: a refresh must not take back what the user moved to since
  if (fitRoute && d.points.length) {
    fitRoute = false;
    map.invalidateSize();                  // on a phone the sheet may just have changed the map's height
    // room below for the time bar, which lies over the map
    map.fitBounds(L.latLngBounds(d.points), { paddingTopLeft: [30, 30], paddingBottomRight: [30, 90] });
  }
}

export function clearSelection() {
  selection.value = null; detailLine = null; shownTrip = null; fitRoute = false;
  if (panelTab.value === 'detail') panelTab.value = 'buses';
  selLayer.clearLayers();
  fadeRoutes(false);
  detail.value = null;
  render();
}

// ---- the time selector ----

/** value: 'YYYY-MM-DDTHH:MM' Warsaw time; empty = live */
export function setTime(value: string | null) {
  const was = atTime.value;
  atTime.value = value || null;
  if (atTime.value) {
    if (!was && selection.value) clearSelection();      // a live vehicle is not a trip of the chosen moment
  } else {
    if (selection.value) clearSelection();
    playback.stop();
    note.value = '';
  }
  refresh();
}

/** plain wall-clock arithmetic on the text: no zone is involved */
export function shiftTime(minutes: number) {
  playback.stop();
  const d = atTime.value ? new Date(atTime.value) : new Date(warsaw(new Date()));
  d.setMinutes(d.getMinutes() + minutes);
  setTime(localInput(d));
}

/** the "Na żywo" toggle: off = the current minute of the time view, where a date can be chosen */
export const toggleLive = () => setTime(atTime.value ? null : warsaw(new Date()));

/** live view: real positions, or where the timetable says the buses are now */
export function setSchedNow(on: boolean) {
  if (schedNow.value === on) return;
  offline.value = false;                   // the next live answer says again
  schedNow.value = on;
  if (selection.value) clearSelection();   // a vehicle (real) and a trip (timetable) are chosen differently
  note.value = ''; meta.value = '';
  refresh();
}

export function setSource(value: '' | 'schedule') {
  source.value = value;
  if (!atTime.value) return;
  if (playing.value) playback.stop(); else loadAt();
}
