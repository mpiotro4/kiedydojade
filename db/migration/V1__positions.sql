-- Stage 1: raw vehicle positions with our trip match and the GTFS-RT trip for comparison.

CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE positions (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    fetched_at      timestamptz NOT NULL,                   -- when we polled the API
    vehicle         text        NOT NULL,                   -- VehicleNumber (numer taborowy)
    line            text        NOT NULL,
    brigade         text        NOT NULL,
    gps_time        timestamptz NOT NULL,                   -- GPS time from the API
    geom            geometry(Point, 4326) NOT NULL,         -- lon/lat; cast to ::geography for distances in metres
    filter_status   text        NOT NULL CHECK (filter_status IN ('ok', 'stale', 'gps_jump')),
    our_trip_id     text,                                   -- our match (GTFS trip_id), NULL if unmatched
    match_status    text        CHECK (match_status IN ('confirmed', 'tentative', 'unmatched')),
    match_reason    text,
    matcher_version integer     NOT NULL,                   -- version of the matching logic that produced the match
    rt_trip_id      text,                                   -- trip_id from GTFS-RT (mkuran.pl) for the same vehicle
    rt_time         timestamptz,                            -- GTFS-RT position time
    UNIQUE (vehicle, gps_time)
);

CREATE INDEX positions_gps_time ON positions (gps_time);

COMMENT ON COLUMN positions.matcher_version IS
    'Processor.MATCHER_VERSION when the row was written; our_trip_id and match_* only mean something together with it';
