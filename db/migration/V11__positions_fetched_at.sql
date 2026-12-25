-- The nightly archive (deploy/archive.sh) takes positions one day of fetched_at at a time: gps_time can be days
-- old on a stale reading, so a day cut by it could still gain rows after it was archived. BRIN, because rows arrive
-- in this order anyway and the index then takes next to no space.
CREATE INDEX positions_fetched_at ON positions USING brin (fetched_at);
