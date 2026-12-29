-- Dev server only (compose.dev.yml, service "cleanup"): deletes old rows without archiving them.
-- psql variables: keep = days of history, keep_heavy = days of positions and forecasts (the two largest tables).
DELETE FROM positions WHERE fetched_at < now() - make_interval(days => :keep_heavy);
DELETE FROM forecasts WHERE service_date < current_date - :keep_heavy;
DELETE FROM segment_crossings WHERE service_date < current_date - :keep;
DELETE FROM segment_crossing_days WHERE service_date < current_date - :keep;
DELETE FROM stop_passages WHERE service_date < current_date - :keep;
-- stop times first, so that deleting the trips does not have to cascade row by row
DELETE FROM timetable_stop_times WHERE service_date < current_date - :keep;
DELETE FROM timetable_trips WHERE service_date < current_date - :keep;
DELETE FROM parking_readings WHERE observed_at < now() - make_interval(days => :keep);
