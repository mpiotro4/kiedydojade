-- Stage 3/4: every forecast the system issued, so that after the bus has passed the stop the forecast can be
-- compared with what happened (and with the timetable). Nothing writes here until a model exists.

CREATE TABLE forecasts (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    issued_at     timestamptz NOT NULL,     -- the moment the forecast was made; it may only use data from before it
    service_date  date        NOT NULL,
    trip_id       text        NOT NULL,
    seq           integer     NOT NULL,     -- GTFS stop_sequence, as in timetable_stop_times and stop_passages
    model_version text        NOT NULL,     -- Forecaster.version(): which model said so
    predicted     timestamptz NOT NULL,     -- best guess of the time of passing the stop
    p10           timestamptz,              -- 80% range around it; NULL if the model gives none
    p90           timestamptz
);
-- Deliberately no foreign keys, as with stop_passages: a lost timetable row must not lose a forecast.

CREATE INDEX forecasts_stop ON forecasts (service_date, trip_id, seq, issued_at);
CREATE INDEX forecasts_issued ON forecasts (issued_at);

COMMENT ON TABLE forecasts IS
    'Compare predicted with stop_passages.actual of the same (service_date, trip_id, seq) for accuracy; issued_at gives the horizon';
