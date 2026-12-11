-- The road network as a graph of segments, and every measured crossing of a segment (PLAN.md, stage 3,
-- "Model odcinków"). Both are views over data already stored: nothing new is collected here.

-- One row per directed segment: two consecutive stops of some trip, over all saved service days.
-- A segment is shared by every line that drives it; an express skipping B has its own segment A -> C.
CREATE VIEW segments AS
SELECT from_stop,
       to_stop,
       percentile_cont(0.5) WITHIN GROUP (ORDER BY length_m) AS length_m,
       array_agg(DISTINCT line ORDER BY line)                 AS lines,
       count(*)                                               AS scheduled_trips,
       min(service_date)                                      AS first_day,
       max(service_date)                                      AS last_day
FROM (SELECT t.line,
             st.service_date,
             st.stop_id                                                                       AS from_stop,
             lead(st.stop_id) OVER (PARTITION BY st.service_date, st.trip_id ORDER BY st.seq) AS to_stop,
             lead(st.along_m) OVER (PARTITION BY st.service_date, st.trip_id ORDER BY st.seq) - st.along_m AS length_m
      FROM timetable_stop_times st
      JOIN timetable_trips t USING (service_date, trip_id)) s
WHERE to_stop IS NOT NULL
GROUP BY from_stop, to_stop;

COMMENT ON VIEW segments IS
    'Directed segments (consecutive stops of a trip) from the saved timetables, with the lines that drive them';

-- One row per measured crossing: a trip passed two consecutive stops of its timetable and both were measured.
-- The next stop comes from the saved timetable (ordered by seq, which need not be contiguous), so a stop the
-- measurement missed breaks the pair instead of making a longer one. Only confirmed matches: a tentative one can
-- put the passage on the wrong trip. The day's timetable must be saved, or that day's crossings are not here.
CREATE VIEW segment_traversals AS
WITH pairs AS (
    SELECT service_date, trip_id, seq AS from_seq, stop_id AS from_stop,
           lead(seq)     OVER w AS to_seq,
           lead(stop_id) OVER w AS to_stop,
           lead(along_m) OVER w - along_m AS length_m
    FROM timetable_stop_times
    WINDOW w AS (PARTITION BY service_date, trip_id ORDER BY seq)
)
SELECT p.service_date,
       p.trip_id,
       a.line,
       a.direction_id,
       a.vehicle,
       split_part(t.service_id, ':', 2)                    AS day_type,   -- PcS / PtS / SbS / NdS ('' if unknown)
       p.from_seq,
       p.from_stop,
       p.to_stop,
       p.length_m,
       a.actual                                            AS started_at,
       b.actual                                            AS ended_at,
       extract(epoch FROM b.actual - a.actual)             AS travel_s,
       extract(epoch FROM b.scheduled - a.scheduled)       AS scheduled_s,
       a.method                                            AS from_method,
       b.method                                            AS to_method,
       least(a.matcher_version, b.matcher_version)         AS matcher_version
FROM pairs p
JOIN timetable_trips t USING (service_date, trip_id)
JOIN stop_passages a ON a.service_date = p.service_date AND a.trip_id = p.trip_id AND a.seq = p.from_seq
JOIN stop_passages b ON b.service_date = p.service_date AND b.trip_id = p.trip_id AND b.seq = p.to_seq
WHERE p.to_seq IS NOT NULL
  AND a.match_status = 'confirmed'
  AND b.match_status = 'confirmed';

COMMENT ON VIEW segment_traversals IS
    'Measured crossings of a segment. A passage time is the departure from a stop (dwell) or the moment of passing it, '
    'so travel_s covers the road from A plus the stop at B. Comparable across lines, unlike scheduled_s, which differs by line';
