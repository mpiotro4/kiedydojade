-- Route shapes, so a position taken from the timetable (no GPS) lies on the road instead of on a straight line
-- between two stops. Keyed by the feed's shape_id alone: shapes rarely change, and the latest saved one is used.
CREATE TABLE timetable_shapes (
    shape_id text        PRIMARY KEY,
    points   jsonb       NOT NULL,                   -- [[lat, lon, along_m], ...] in route order
    saved_at timestamptz NOT NULL DEFAULT now()
);

COMMENT ON COLUMN timetable_shapes.points IS
    'along_m is the distance from the start of the shape in metres, the same scale as timetable_stop_times.along_m';
