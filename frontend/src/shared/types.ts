// The JSON the backend sends (Jackson, snake_case). Mirrors WebJson, ScheduleJson, PlanJson, DiagJson,
// ParkingJson and AgreementStats in backend/*/src/main/java/pl/kiedydojade; keep the two in step.

export type LatLon = [number, number];

// ---- live map (WebJson) ----

export interface MatchedVehicle {
  line: string; brigade: string; vehicle: string; lat: number; lon: number; age_s: number;
  time: string; rt_trip_id: string | null; status: string; note: string; trip_id: string;
  direction: string; variant: string; trip_start: string; last_stop: string | null;
  last_stop_scheduled: string | null; last_stop_actual: string | null; last_stop_method: string | null;
  delay_min: number | null; delay_note: string;
  /** the part of delay_min lost since en_route_from, the first stop measured (en_route_whole: the trip's first one) */
  en_route_min: number | null; en_route_from: string | null; en_route_whole: boolean;
  rt_agrees: boolean | null; dist_from_route_m: number;
  direction_id: string; bearing: number | null;
  /** HH:MM of the last position, when the bus went silent on its way */
  lost_since: string | null;
}

export interface UnmatchedVehicle {
  line: string; brigade: string; vehicle: string; lat: number; lon: number; age_s: number;
  time: string; rt_trip_id: string | null; reason: string;
}

export interface LiveSnapshot {
  now: string | null; lines: string[]; vehicles: MatchedVehicle[]; unmatched: UnmatchedVehicle[];
  last_poll: string | null; offline: boolean; next_poll_in_s: number | null;
}

/** status: matched/tentative (recorded), scheduled (timetable), unmatched */
export interface AtBus {
  line: string; brigade: string; vehicle: string | null; lat: number; lon: number; time: string;
  trip_id: string | null; direction: string; direction_id: string; status: string; delay_min: number | null;
  last_stop: string | null; last_stop_scheduled: string | null; last_stop_actual: string | null; bearing: number | null;
}

export type SnapshotMode = 'recorded' | 'schedule';

export interface AtSnapshot { at: string; mode: SnapshotMode; note: string; buses: AtBus[] }

export interface Frame { t: number; mode: SnapshotMode; buses: AtBus[] }

/** /api/frames as sent: a bus is an array, its trip and last stop are indexes into `trips` and `stops` */
export type PackedBus = [trip: number, lat: number, lon: number, time: string, status: string, delay_min: number | null,
  last_stop: number | null, last_stop_scheduled: string | null, last_stop_actual: string | null, bearing: number | null];
export type FrameTrip = Pick<AtBus, 'line' | 'brigade' | 'vehicle' | 'trip_id' | 'direction' | 'direction_id'>;
export interface PackedFrames {
  step_s: number; note: string; trips: FrameTrip[]; stops: string[];
  frames: { t: number; mode: SnapshotMode; buses: PackedBus[] }[];
}

export interface Forecast { at: string; p10: string | null; p90: string | null; model: string }

/** A forecast made earlier for a stop (kept in the forecasts table): when, and what it said. */
export interface IssuedForecast { issued: string; at: string; p10: string | null; p90: string | null; model: string }

export interface StopDetail {
  seq: number; name: string; request_stop: boolean; lat: number; lon: number; scheduled: string;
  actual: string | null; method: string | null; delay_min: number | null; forecast: Forecast | null;
  issued: IssuedForecast[];
}

export interface TripDetail {
  trip_id: string; line: string; direction: string; direction_id: string; brigade: string;
  points: LatLon[]; stops: StopDetail[];
  /** live vehicles only: silent now (since HH:MM), and the times it was silent earlier on this trip */
  lost_since: string | null; gaps: { from: string; to: string }[];
}

/** One stop of a vehicle's day: t = minutes since the service day's midnight; lo/hi/mid in minutes after the timetable */
export interface DayStop {
  seq: number; name: string; scheduled: string; actual: string; t: number; delay_min: number;
  lo: number | null; hi: number | null; mid: number | null; hit: boolean | null;
  /** the same forecast as clock times (HH:MM) */
  at: string | null; p10: string | null; p90: string | null;
}

export interface DayTrip { trip_id: string; line: string; direction: string; brigade: string; stops: DayStop[] }

/** a vehicle's service day: its trips in the order it ran them */
export interface VehicleDay { vehicle: string; date: string; trips: DayTrip[] }

/** one vehicle's work on one brigade of a line; a line's day is all of them (no forecasts in the stops) */
export interface LineRun { brigade: string; vehicle: string; trips: DayTrip[] }
export interface LineDay { line: string; date: string; runs: LineRun[] }

/** a vehicle's run of one line on a day: its brigade and when it was first and last measured (HH:MM) */
export interface DayRun { line: string; brigade: string; vehicle: string; from: string; to: string }

export interface DayVehicles { date: string; vehicles: DayRun[] }

export interface Route {
  line: string; direction_id: string; headsign: string; points: LatLon[];
  variants: LatLon[][];   // the direction's other shapes (short, extended, depot trips), most used first
  stops: { name: string; lat: number; lon: number; request_stop: boolean }[];
}

/** when the shown data was fetched and made (/api/sources) */
export interface Sources { positions_fetched_at: string | null; timetable_made_at: string | null; timetable_fetched_at: string | null }

export interface Basemap { url: string; subdomains: string; attribution: string; max_native_zoom: number; dimmed: boolean }

// ---- timetable (ScheduleJson) ----

export interface ScheduleOptions {
  lines: string[]; line: string; date: string;
  directions: { id: string; headsign: string; stops: { stop_id: string; name: string }[] }[];
}

export interface ScheduleRow {
  trip_id: string; vehicle: string | null; brigade: string; headsign: string; variant: string; scheduled: string; day_offset: number;
  scheduled_at: number; actual: string | null; delay_min: number | null; method: string | null; forecast: Forecast | null;
  en_route_min: number | null; en_route_from: string | null;
}

export interface Schedule {
  at: string; date: string; weekday: string; line: string; direction_id: string; headsign: string;
  stop_id: string; stop_name: string; next_index: number;
  summary: { trips: number; measured: number; mean_delay_min: number | null; max_delay_min: number | null };
  rows: ScheduleRow[];
}

// ---- parking (ParkingJson) ----

export interface ParkingLot {
  id: string; name: string; capacity: number | null; lat: number | null; lon: number | null;
  free: number; at: string; stale: boolean;
}

export interface ParkingChart {
  lot_id: string; name: string; capacity: number | null; weekday: number; weekday_name: string; date: string | null;
  days: number; bucket_min: number;
  profile: { minute: number; avg: number; p10: number; p90: number; samples: number }[];
  day: { minute: number; free: number }[];
}

// ---- diagnostics (DiagJson) ----

export interface DiagVehicle {
  vehicle: string; line: string; brigade: string; presence: 'online' | 'stale_gps' | 'missing';
  gps_time: string; gps_age_s: number; seen_at: string; seen_age_s: number; match_status: string | null;
  reason: string | null; headsign: string | null; delay_min: number | null; rt_agrees: boolean | null;
  lat: number; lon: number;
}

export interface PollRow {
  at: string; ok: boolean; fetched: number; stored: number; duplicates: number; stale: number; gps_jumps: number;
  matched: number; unmatched: number; rt_vehicles: number; ms: number; error: string | null;
}

export interface Storage {
  database_bytes: number; tables: { name: string; rows: number; total_bytes: number; data_bytes: number }[];
  oldest_position: string | null; newest_position: string | null; span_days: number | null;
  growth_bytes_per_day: number | null; positions_per_day: { day: string; positions: number }[];
}

export interface Diag {
  now: string; started_at: string; uptime_s: number;
  jvm: { used_mb: number; max_mb: number; threads: number };
  config: { lines: string[]; poll_interval_s: number; collection_hours: string[]; matcher_version: number; timetable_days_ahead: number };
  poll: {
    last_poll: string | null; last_poll_age_s: number | null; last_success: string | null; last_success_age_s: number | null;
    consecutive_failures: number; last_error: string | null; expected_interval_s: number; recent: PollRow[];
  };
  vehicles: DiagVehicle[];
  silent: { line: string; brigade: string; trip_id: string; headsign: string; from: string; to: string;
            last_vehicle: string | null; last_seen: string | null; last_seen_age_s: number | null }[];
  timetable: { day: string | null; trips: number; loaded_at: string | null; service_dates: string[]; has_today: boolean };
  db: {
    last_fetched_at: string | null; last_fetched_age_s: number | null; positions_last_hour: number;
    vehicles_last_ten_min: number; passages_today: number; timetable_days: string[]; storage: Storage | null;
  } | null;
  db_error: string | null;
}

export interface LogLine { at: string; level: string; logger: string; message: string }

// ---- agreement (AgreementStats) ----

export interface Agreement {
  counts: { total: number; both: number | null; agree: number | null; disagree: number | null; only_ours: number | null;
            only_rt: number | null; neither: number | null; first: string | null; last: string | null };
  by_status: { match_status: string; n: number; agree: number | null; with_rt: number | null }[];
  mismatches: { vehicle: string; brigade: string; our_trip_id: string; rt_trip_id: string; match_status: string;
                from_time: string; to_time: string; n: number; lat: number; lon: number }[];
  unmatched_reasons: { match_reason: string; n: number }[];
  filter_counts: { filter_status: string; n: number }[];
}

// ---- trip planner (PlanJson) ----

export type PlanMode = 'metro' | 'tram' | 'bus';

/** a stop to choose: all its poles and the metro station there; town: null in Warsaw; aka: its other names */
export interface PlanPlace { id: string; name: string; town: string | null; aka: string[]; lat: number; lon: number; modes: PlanMode[]; lines: string[] }

export interface PlanPlaces { last_day: string; places: PlanPlace[] }

export interface PlanPoint { name: string; code: string | null; lat: number; lon: number }

export interface PlanPathStop { name: string; code: string | null; lat: number; lon: number; scheduled: string; expected: string }

export interface PlanVehicle { lat: number; lon: number; age_s: number; last_stop: string | null; delay_min: number | null }

/** what a ride's times rest on: the vehicle's position, the model alone, the timetable, a missing vehicle, the metro's frequency */
export type PlanSource = 'live' | 'forecast' | 'schedule' | 'unseen' | 'unmeasured' | 'frequency';

interface PlanLegTimes {
  from: PlanPoint; to: PlanPoint;
  departure_at: number; departure_scheduled: string; departure_expected: string; departure_delay_min: number | null;
  arrival_at: number; arrival_scheduled: string; arrival_expected: string; arrival_delay_min: number | null;
  duration_min: number; stops: PlanPathStop[]; path: LatLon[];
}
export interface PlanWalk extends PlanLegTimes { type: 'walk' }
export interface PlanRide extends PlanLegTimes {
  type: 'ride'; mode: PlanMode; line: string; headsign: string; wait_min: number | null; tight: boolean; source: PlanSource;
  headway_s: number | null; vehicle: PlanVehicle | null; direction_id: string; stop_id: string; arrival_scheduled_at: number;
}
export type PlanLeg = PlanWalk | PlanRide;

/** the times are the expected ones; scheduled: the same way by the timetable alone */
export interface PlanJourney {
  id: string; departure_at: number; departure: string; arrival_at: number; arrival: string; duration_min: number;
  scheduled: { departure: string; arrival: string; duration_min: number }; later_min: number;
  arrival_p10: string | null; arrival_p90: string | null; forecast: boolean; changes: number; walk_min: number; tight: boolean;
  legs: PlanLeg[];
}

export interface Plan {
  at: string; at_epoch: number; live: boolean; forecast: boolean; positions: boolean; from: PlanPoint; to: PlanPoint; journeys: PlanJourney[];
}

/** the delay of the same run at the stop on earlier days */
export interface PlanUsual { n: number; median: number | null; min: number | null; max: number | null }

// ---- heatmap (HeatmapJson) ----

/** a road segment between two consecutive stops, drawn along the route */
export interface HeatSegment { from: string; to: string; from_name: string; to_name: string; lines: string[]; points: LatLon[] }

export interface HeatSegments { lines: string[]; segments: HeatSegment[] }

/** one segment's crossings in the window (seconds); typical_s: the all-day median of the same days */
export interface HeatCell {
  from: string; to: string; n: number; median_s: number; p10_s: number; p90_s: number;
  scheduled_s: number | null; typical_s: number; typical_n: number;
}

export interface Heat {
  from: string; to: string; days: string; slot_from: number; slot_to: number; line: string | null; min_n: number;
  segments: HeatCell[];
}
