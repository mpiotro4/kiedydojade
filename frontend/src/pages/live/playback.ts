import { getJson, query } from '../../shared/api';
import { warsaw } from '../../shared/format';
import { t } from '../../shared/i18n';
import type { AtBus, Frame, PackedFrames } from '../../shared/types';
import { atBus, clearBuses, loadAt, setTime, showAtTables, showBuses, showTripDetail } from './controller';
import { atTime, error, lineOn, modeLabel, note, playing, source, speed } from './state';

// Smooth playback: frames 30 s apart are fetched ahead, and the buses are moved between them every animation frame.

const STEP = 30, CHUNK = 40;
let frames: Frame[] = [], bufferEnd = 0, simT = 0, lastTs = 0, raf = 0, run = 0, fetching = false;
/** after a failed chunk (e.g. 503 when the server is busy) the next try waits until then, epoch ms */
let retryAt = 0;
const RETRY_MS = 3000;
let shownFrame: Frame | null = null;

/** the simulated moment, epoch seconds */
export const simTime = () => simT;

/** the table is redrawn at the next animation frame (after a change of lines) */
export function redrawTable() { shownFrame = null; }

function unpack({ trips, stops, frames }: PackedFrames): Frame[] {
  return frames.map(f => ({
    t: f.t, mode: f.mode,
    buses: f.buses.map(([trip, lat, lon, time, status, delay_min, stop, last_stop_scheduled, last_stop_actual, bearing]): AtBus => ({
      ...trips[trip], lat, lon, time, status, delay_min, last_stop: stop == null ? null : stops[stop],
      last_stop_scheduled, last_stop_actual, bearing,
    })),
  }));
}

/** time: a Warsaw local string or an ISO instant; quiet: a next chunk, fetched while the playback runs */
async function fetchFrames(time: string, token: number, quiet = false) {
  fetching = true;
  try {
    const j = await getJson<PackedFrames>('/api/frames?' + query({ time, step: STEP, count: CHUNK, source: source.value }), quiet);
    if (token !== run) return;                           // stopped while loading
    frames.push(...unpack(j));
    if (frames.length) bufferEnd = frames[frames.length - 1].t;
    note.value = j.note;
    retryAt = 0;
  } catch (e) {
    error.value = t.common.loadError(e);
    retryAt = Date.now() + RETRY_MS;                     // not again at the very next animation frame
  } finally { fetching = false; }
}

export async function start() {
  if (!atTime.value) setTime(warsaw(new Date(Date.now() - 60 * 60000)));   // nothing chosen: replay the last hour
  const token = ++run;
  playing.value = true; frames = []; shownFrame = null; retryAt = 0;
  await fetchFrames(atTime.value!, token);
  if (token !== run) return;                             // stopped or restarted meanwhile
  if (!frames.length) { stop(); return; }
  simT = frames[0].t; lastTs = 0;
  clearBuses();
  raf = requestAnimationFrame(tick);
}

/** stops a playback and leaves a plain picture of the minute it reached */
export function stop() {
  const was = playing.value;
  if (raf) cancelAnimationFrame(raf);
  raf = 0; run++; frames = [];
  playing.value = false;
  if (was && atTime.value) loadAt();
}

function tick(ts: number) {
  const dt = lastTs ? Math.min((ts - lastTs) / 1000, 0.5) : 0;
  lastTs = ts;
  simT += dt * speed.value;
  const ahead = Math.max(600, speed.value * 10);        // keep this much simulated time loaded in front
  if (!fetching && Date.now() >= retryAt && bufferEnd - simT < ahead) fetchFrames(new Date((bufferEnd + STEP) * 1000).toISOString(), run, true);
  if (simT > bufferEnd) simT = bufferEnd;                // waiting for the next chunk
  let i = frames.findIndex((f, k) => k + 1 < frames.length && simT >= f.t && simT < frames[k + 1].t);
  if (i < 0) i = frames.length - 2;
  if (i >= 0) {
    const a = frames[i], b = frames[i + 1];
    drawBetween(a, b, Math.min(1, Math.max(0, (simT - a.t) / (b.t - a.t))));
    if (a !== shownFrame) {
      shownFrame = a;
      showAtTables(a.buses);
      showTripDetail(false);
      frames = frames.slice(Math.max(0, i - 1));         // forget what is behind us
      atTime.value = warsaw(new Date(simT * 1000));
      modeLabel.value = (a.mode === 'schedule' ? t.live.modeSchedule : t.live.modeRecorded) + atTime.value.replace('T', ' ');
    }
  }
  raf = requestAnimationFrame(tick);
}

/** every bus in frame a, moved the fraction f of the way to where frame b has it (same vehicle or trip) */
function drawBetween(a: Frame, b: Frame, f: number) {
  const key = (x: AtBus) => x.vehicle ?? x.trip_id;
  const next = new Map(b.buses.map(x => [key(x), x]));
  showBuses(a.buses.filter(x => lineOn(x.line)).map(x => {
    const y = next.get(key(x)), m = atBus(x);
    if (y) { m.lat = x.lat + (y.lat - x.lat) * f; m.lon = x.lon + (y.lon - x.lon) * f; }
    return m;
  }));
}
