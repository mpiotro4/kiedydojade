-- The stored crossings, packed: one row per service day, line and segment with the day's crossings in three parallel
-- arrays, instead of one row per crossing (V9). With all lines a weekday has about half a million crossings; a few
-- weeks of them no longer fitted in the memory of the database, and rewriting today's and yesterday's every ten
-- minutes left the table and its index bloated, until the heatmap's query ran into the statement timeout.
-- The table is emptied here and filled again from the passages by the next runs of the job.
DROP TABLE segment_crossings;

CREATE TABLE segment_crossings (
    service_date date       NOT NULL,
    line         text       NOT NULL,
    day_type     text       NOT NULL,           -- as in segment_traversals, never ''
    from_stop    text       NOT NULL,
    to_stop      text       NOT NULL,
    slots        smallint[] NOT NULL,           -- half hour of the day (Warsaw) each crossing started in, 0..47
    travel_s     smallint[] NOT NULL,           -- whole seconds
    scheduled_s  smallint[] NOT NULL            -- whole seconds; 0: the timetable gives no time
);

-- a day is replaced as a whole, and the heatmap reads whole days
CREATE INDEX segment_crossings_day ON segment_crossings (service_date);

DELETE FROM segment_crossing_days;
