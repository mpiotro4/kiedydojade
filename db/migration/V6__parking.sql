-- Free parking spaces (city open data), collected over time so that a typical day can be drawn and predicted.
CREATE TABLE parking_lots (
    lot_id   text PRIMARY KEY,
    name     text NOT NULL,
    capacity integer,                 -- NULL if the feed does not say
    lat      double precision,
    lon      double precision,
    seen_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE parking_readings (
    lot_id      text        NOT NULL,
    observed_at timestamptz NOT NULL,
    free        integer     NOT NULL,
    PRIMARY KEY (lot_id, observed_at)
);
-- Deliberately no foreign key, as with stop_passages: a reading is never lost with its lot.
