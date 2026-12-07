-- Two things the forecast needs to tell measurements apart.

-- The feed's kind of day for each trip. The date alone does not say it: a public holiday on a Wednesday runs
-- the Sunday timetable. The feed's service_id says so (the Warsaw feed from mkuran.pl: '2026-12-06:NdS',
-- the part after the colon is the kind of day: PcS weekday, PtS Friday, SbS Saturday, NdS Sunday/holiday).
-- Rows saved before this migration have no value; the next save of the day fills it.
ALTER TABLE timetable_trips ADD COLUMN service_id text NOT NULL DEFAULT '';
ALTER TABLE timetable_trips ALTER COLUMN service_id DROP DEFAULT;

-- How sure the match of the bus to its trip was when the passage was found. A tentative match can put the stop
-- on the wrong trip, so the forecast can leave those out. Rows saved before this migration have no value.
ALTER TABLE stop_passages ADD COLUMN match_status text CHECK (match_status IN ('confirmed', 'tentative'));
