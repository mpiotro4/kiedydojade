import { computed, signal } from '@preact/signals';
import type { Route, TripDetail } from '../../shared/types';

// Everything the live page shows is decided here. The controller (controller.ts) changes these signals, the
// components read them; the map is drawn by the controller (Leaflet is not Preact).

/**
 * Which picture the page shows:
 * - atTime null, schedNow false: live, real positions (/api/live)
 * - atTime null, schedNow true: live, where the timetable says the buses are now (/api/at?source=schedule)
 * - atTime set: a chosen moment, 'YYYY-MM-DDTHH:MM' Warsaw time (/api/at); playing: smooth playback from it
 */
export const atTime = signal<string | null>(null);
export const schedNow = signal(false);
/** live, but the server has no fresh positions from the city: the timetable's are shown, whatever schedNow says */
export const offline = signal(false);
export const playing = signal(false);
/** for a chosen moment: '' = recorded for the past and timetable for the future, 'schedule' = timetable only */
export const source = signal<'' | 'schedule'>('');

/** playback speed: simulated seconds per real second */
export const SPEEDS = [1, 2, 5, 10, 20, 30, 60, 120, 300];
export const speedIndex = signal(5);
export const speed = computed(() => SPEEDS[speedIndex.value]);

/** live: a vehicle (detail from /api/vehicle); chosen moment: a trip (detail from /api/trip) */
export type Selection = { kind: 'vehicle'; id: string } | { kind: 'trip'; id: string };
export const selection = signal<Selection | null>(null);
/** the selected trip's stops, or why there are none */
export const detail = signal<{ title: string; trip: TripDetail } | { message: string } | null>(null);

/** the lines the server collects, in its configured order, and the ones the user chose to see (null: not known yet) */
export const allLines = signal<string[]>([]);
export const shownLines = signal<Set<string> | null>(null);
export const lineOn = (line: string) => !shownLines.value || shownLines.value.has(line);

/** routes are drawn only when at most this many lines are chosen (the selected bus's trip is always drawn) */
export const MAX_ROUTE_LINES = 10;
/** the drawn routes */
export const routes = signal<Route[]>([]);

/** One row of the vehicles table, whatever the source. Live-only columns are undefined in the time views. */
export interface BusRow {
  key: string;
  mapKey: string;                                      // the bus's key on the map (for hover)
  select: Selection | null;
  tentative: boolean;
  title?: string;
  line: string; direction: string; brigade: string; vehicle: string | null;
  lastStop: string | null; lastStopNote?: string;      // lastStopNote: shown when there is no last stop (live)
  scheduled: string | null; actual: string | null; method?: string | null;
  delay: number | null; delayNote?: string;            // against the timetable
  enRoute?: number | null; enRouteTitle?: string;      // the part lost on the road, and since when (live)
  enRouteFrom?: string | null;                         // set when it covers only a part of the trip: since this stop
  lostSince?: string | null;                           // no signal since HH:MM (live)
  ageS?: number; tripId: string | null;
  rt?: { agrees: boolean | null; tripId: string | null };
}

export interface UnmatchedRow { key: string; mapKey: string; line: string; brigade: string; vehicle: string | null; reason: string; ageS?: number; rtTripId?: string | null }

export const tables = signal<{ buses: BusRow[]; unmatched: UnmatchedRow[] }>({ buses: [], unmatched: [] });

// the status line
export const meta = signal('');
export const error = signal('');
export const note = signal('');
/** "nagrane · 2026-12-06 12:00" while a moment is shown */
export const modeLabel = signal('');
/** when the server polls the city API next (ms since epoch); null: unknown */
export const nextPollAt = signal<number | null>(null);

/** the bus under the pointer, on the map or in a table (its map key) */
export const hovered = signal<string | null>(null);

/** the side panel's tab; selecting a bus opens its detail */
export type PanelTab = 'buses' | 'unmatched' | 'detail';
export const panelTab = signal<PanelTab>('buses');

/** phones and narrow windows: the panel is a sheet over the map (live.css), pulled up as far as this */
export type Sheet = 'peek' | 'half' | 'full';
export const sheet = signal<Sheet>('half');
