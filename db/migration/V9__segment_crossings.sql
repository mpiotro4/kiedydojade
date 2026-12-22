-- The heatmap's crossings, stored. The segment_traversals view (V7) walks the whole timetable of the chosen days
-- and joins the passages twice, which on weeks of all lines takes longer than a page query may run. A job fills
-- this table from the view one service day at a time; the heatmap reads only the table.
CREATE TABLE segment_crossings (
    service_date date     NOT NULL,
    line         text     NOT NULL,
    day_type     text     NOT NULL,              -- as in segment_traversals, never ''
    from_stop    text     NOT NULL,
    to_stop      text     NOT NULL,
    slot         smallint NOT NULL,              -- half hour of the day (Warsaw) the crossing started in, 0..47
    travel_s     real     NOT NULL,
    scheduled_s  real
);

-- a day is replaced as a whole
CREATE INDEX segment_crossings_day ON segment_crossings (service_date);
-- the heatmap groups by segment: read in that order, from the index alone, nothing has to be sorted on disk
CREATE INDEX segment_crossings_segment ON segment_crossings (from_stop, to_stop)
    INCLUDE (service_date, line, day_type, slot, travel_s, scheduled_s);

-- Which days are in the table. A day that is not complete yet (today, yesterday: trips run past midnight) is
-- built again on the next run; a complete one is left alone.
CREATE TABLE segment_crossing_days (
    service_date date        PRIMARY KEY,
    complete     boolean     NOT NULL,
    built_at     timestamptz NOT NULL DEFAULT now()
);
