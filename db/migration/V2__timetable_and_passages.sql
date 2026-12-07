-- Stage 2: the timetable as it was on each service day, and the stop passages we measured against it.

-- The day's timetable of the collected lines. The feed is replaced every night, so history needs its own copy.
-- Saved again (replaced) whenever the app loads that day's feed; one service day holds the latest version.
CREATE TABLE timetable_trips (
    service_date date NOT NULL,
    trip_id      text NOT NULL,                  -- GTFS trip_id
    line         text NOT NULL,
    brigade      text NOT NULL,                  -- block_short_name: how a vehicle is matched to a trip
    direction_id text NOT NULL,
    headsign     text NOT NULL,
    variant      text NOT NULL,
    shape_id     text NOT NULL,
    saved_at     timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (service_date, trip_id)
);

CREATE TABLE timetable_stop_times (
    service_date date             NOT NULL,
    trip_id      text             NOT NULL,
    seq          integer          NOT NULL,      -- GTFS stop_sequence
    stop_id      text             NOT NULL,
    stop_name    text             NOT NULL,      -- name + pole number, e.g. 'Żerań FSO 03'
    stop_lat     double precision NOT NULL,
    stop_lon     double precision NOT NULL,
    arrival      timestamptz      NOT NULL,
    departure    timestamptz      NOT NULL,
    along_m      double precision NOT NULL,      -- distance from the start of the trip's shape
    request_stop boolean          NOT NULL,      -- on demand
    PRIMARY KEY (service_date, trip_id, seq),
    FOREIGN KEY (service_date, trip_id) REFERENCES timetable_trips ON DELETE CASCADE
);

-- One row per stop a bus passed: the data the forecast is built from. Kept indefinitely, unlike `positions`.
-- Deliberately no foreign key to the timetable tables: a failed timetable save must not lose measurements.
CREATE TABLE stop_passages (
    service_date    date             NOT NULL,
    trip_id         text             NOT NULL,
    seq             integer          NOT NULL,   -- GTFS stop_sequence, as in timetable_stop_times
    line            text             NOT NULL,
    direction_id    text             NOT NULL,
    brigade         text             NOT NULL,
    vehicle         text             NOT NULL,
    stop_id         text             NOT NULL,
    scheduled       timestamptz      NOT NULL,   -- departure from the stop; arrival at the last stop
    actual          timestamptz      NOT NULL,
    delay_min       double precision NOT NULL,   -- actual - scheduled, negative = early
    method          text             NOT NULL CHECK (method IN ('dwell', 'interpolated', 'arrival')),
    matcher_version integer          NOT NULL,
    recorded_at     timestamptz      NOT NULL DEFAULT now(),
    PRIMARY KEY (service_date, trip_id, seq)     -- a stop of a trip is measured once; the first measurement stays
);

CREATE INDEX stop_passages_actual ON stop_passages (actual);
CREATE INDEX stop_passages_stop ON stop_passages (line, direction_id, stop_id, actual);

COMMENT ON COLUMN stop_passages.method IS
    'dwell: last reading while standing at the stop; interpolated: between two readings either side of it; arrival: reached the last stop';
