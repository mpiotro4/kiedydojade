package pl.kiedydojade.adapter.db.bus;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import pl.kiedydojade.adapter.db.ShapeCodec;
import pl.kiedydojade.domain.bus.FleetBus;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.timetable.TripSchedule;
import pl.kiedydojade.core.bus.port.FleetHistory;

/** The time selector's data: {@code positions}/{@code stop_passages} for the past, {@code timetable_*} for the plan. */
public final class JdbcFleetHistory implements FleetHistory {
    /** GPS readings come every 20-40 s; a bus not heard from for longer than this was not on the map then. */
    static final Duration MAX_AGE = Duration.ofSeconds(120);

    private final JdbcClient sql;

    public JdbcFleetHistory(JdbcTemplate jdbc) {
        this.sql = JdbcClient.create(jdbc);
    }

    @Override
    public List<FleetBus> recordedAt(Instant at) {
        LocalDate day = Times.local(at).toLocalDate();
        return sql.sql("""
                SELECT p.vehicle, p.line, p.brigade, p.gps_time, ST_Y(p.geom) AS lat, ST_X(p.geom) AS lon,
                       p.our_trip_id, p.match_status, t.headsign, t.direction_id,
                       sp.delay_min, sp.scheduled, sp.actual, st.stop_name
                FROM (SELECT DISTINCT ON (vehicle) *
                      FROM positions
                      WHERE gps_time <= :at AND gps_time > :from AND filter_status = 'ok'
                      ORDER BY vehicle, gps_time DESC) p
                LEFT JOIN LATERAL (SELECT * FROM timetable_trips x
                                   WHERE x.trip_id = p.our_trip_id AND x.service_date <= :day
                                   ORDER BY x.service_date DESC LIMIT 1) t ON true
                LEFT JOIN LATERAL (SELECT * FROM stop_passages s
                                   WHERE s.service_date = t.service_date AND s.trip_id = t.trip_id AND s.actual <= :at
                                   ORDER BY s.seq DESC LIMIT 1) sp ON true
                LEFT JOIN timetable_stop_times st
                       ON st.service_date = sp.service_date AND st.trip_id = sp.trip_id AND st.seq = sp.seq
                ORDER BY p.line, p.brigade, p.vehicle""")
                .param("at", Timestamp.from(at)).param("from", Timestamp.from(at.minus(MAX_AGE)))
                .param("day", day)
                .query((rs, n) -> new FleetBus(rs.getString("line"), rs.getString("brigade"), rs.getString("vehicle"),
                        rs.getDouble("lat"), rs.getDouble("lon"), rs.getTimestamp("gps_time").toInstant(),
                        rs.getString("our_trip_id"), rs.getString("headsign"), rs.getString("direction_id"),
                        rs.getString("our_trip_id") == null ? "unmatched" : rs.getString("match_status"),
                        rs.getObject("delay_min") == null ? null : rs.getDouble("delay_min"),
                        rs.getString("stop_name"), instant(rs.getTimestamp("scheduled")),
                        instant(rs.getTimestamp("actual"))))
                .list();
    }

    @Override
    public List<FleetBus> scheduledAt(Instant at) {
        LocalDate day = Times.local(at).toLocalDate();
        // the last stop already left, and the next one: the bus is somewhere between them
        record Leg(String line, String brigade, String tripId, String directionId, String headsign, String fromName,
                   double fromLat, double fromLon, Instant departure, double toLat, double toLon, Instant arrival,
                   String shapeId, double fromAlong, double toAlong) {}
        List<Leg> legs = sql.sql("""
                SELECT t.line, t.brigade, t.trip_id, t.direction_id, t.headsign, a.stop_name AS from_name,
                       a.stop_lat AS from_lat, a.stop_lon AS from_lon, a.departure,
                       b.stop_lat AS to_lat, b.stop_lon AS to_lon, b.arrival,
                       t.shape_id, a.along_m AS from_along, b.along_m AS to_along
                FROM timetable_trips t
                JOIN LATERAL (SELECT * FROM timetable_stop_times s
                              WHERE s.service_date = t.service_date AND s.trip_id = t.trip_id AND s.departure <= :at
                              ORDER BY s.seq DESC LIMIT 1) a ON true
                JOIN LATERAL (SELECT * FROM timetable_stop_times s
                              WHERE s.service_date = t.service_date AND s.trip_id = t.trip_id AND s.seq > a.seq
                              ORDER BY s.seq LIMIT 1) b ON true
                WHERE t.service_date BETWEEN :prev AND :day
                ORDER BY t.line, t.brigade, a.departure""")
                .param("at", Timestamp.from(at)).param("prev", day.minusDays(1)).param("day", day)
                .query((rs, n) -> new Leg(rs.getString("line"), rs.getString("brigade"), rs.getString("trip_id"),
                        rs.getString("direction_id"), rs.getString("headsign"), rs.getString("from_name"),
                        rs.getDouble("from_lat"), rs.getDouble("from_lon"), rs.getTimestamp("departure").toInstant(),
                        rs.getDouble("to_lat"), rs.getDouble("to_lon"), rs.getTimestamp("arrival").toInstant(),
                        rs.getString("shape_id"), rs.getDouble("from_along"), rs.getDouble("to_along")))
                .list();
        Map<String, Polyline> shapes = shapes(legs.stream().map(Leg::shapeId).distinct().toList());
        return legs.stream().map(l -> {
            double span = Times.seconds(l.departure(), l.arrival());
            double f = span <= 0 ? 1 : Math.clamp(Times.seconds(l.departure(), at) / span, 0, 1);
            // on the route shape between the two stops; a straight line if the shape was not stored
            Polyline shape = shapes.get(l.shapeId());
            double lat = l.fromLat() + (l.toLat() - l.fromLat()) * f, lon = l.fromLon() + (l.toLon() - l.fromLon()) * f;
            // direction of travel: along the shape there, else from this stop towards the next
            double bearing = Math.toDegrees(Math.atan2((l.toLon() - l.fromLon()) * Math.cos(Math.toRadians(l.fromLat())),
                    l.toLat() - l.fromLat()));
            if (shape != null && l.toAlong() > l.fromAlong()) {
                double along = l.fromAlong() + (l.toAlong() - l.fromAlong()) * f;
                double[] ll = shape.latLonAt(along);
                lat = ll[0];
                lon = ll[1];
                bearing = shape.bearingAt(along);
            }
            return new FleetBus(l.line(), l.brigade(), null, lat, lon, at, l.tripId(), l.headsign(), l.directionId(),
                    "scheduled", null, l.fromName(), l.departure(), null, Math.round(((bearing % 360) + 360) % 360));
        }).toList();
    }

    @Override
    public Optional<TripSchedule> tripAt(String tripId, Instant at) {
        LocalDate day = Times.local(at).toLocalDate();
        record Row(String line, String headsign, String directionId, String brigade, String shapeId,
                   TripSchedule.Stop stop) {}
        List<Row> rows = sql.sql("""
                SELECT t.line, t.headsign, t.direction_id, t.brigade, t.shape_id, s.seq, s.stop_id, s.stop_name, s.request_stop, s.stop_lat,
                       s.stop_lon, s.departure, sp.actual, sp.method, sp.delay_min
                FROM (SELECT * FROM timetable_trips WHERE trip_id = :trip AND service_date <= :day
                      ORDER BY service_date DESC LIMIT 1) t
                JOIN timetable_stop_times s ON s.service_date = t.service_date AND s.trip_id = t.trip_id
                LEFT JOIN stop_passages sp ON sp.service_date = s.service_date AND sp.trip_id = s.trip_id
                                          AND sp.seq = s.seq AND sp.actual <= :at
                ORDER BY s.seq""")
                .param("trip", tripId).param("day", day).param("at", Timestamp.from(at))
                .query((rs, n) -> new Row(rs.getString("line"), rs.getString("headsign"), rs.getString("direction_id"),
                        rs.getString("brigade"), rs.getString("shape_id"), new TripSchedule.Stop(rs.getInt("seq"), rs.getString("stop_id"), rs.getString("stop_name"),
                        rs.getBoolean("request_stop"), rs.getDouble("stop_lat"), rs.getDouble("stop_lon"),
                        rs.getTimestamp("departure").toInstant(), instant(rs.getTimestamp("actual")),
                        rs.getString("method"), rs.getObject("delay_min") == null ? null : rs.getDouble("delay_min"))))
                .list();
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        Row first = rows.getFirst();
        Polyline shape = shapes(List.of(first.shapeId())).get(first.shapeId());
        List<double[]> line = shape == null ? List.of() : shape.latLons();
        return Optional.of(new TripSchedule(tripId, first.line(), first.headsign(), first.directionId(),
                first.brigade(), rows.stream().map(Row::stop).toList(), line));
    }

    /** The stored shapes with these ids; one that is missing or unreadable is simply left out (callers draw straight lines). */
    private Map<String, Polyline> shapes(List<String> ids) {
        Map<String, Polyline> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        sql.sql("SELECT shape_id, points::text AS points FROM timetable_shapes WHERE shape_id IN (:ids)")
                .param("ids", ids).query((rs, n) -> {
                    try {
                        out.put(rs.getString("shape_id"), ShapeCodec.decode(rs.getString("points")));
                    } catch (IllegalArgumentException e) {
                        // unreadable: fall back to straight lines
                    }
                    return null;
                }).list();
        return out;
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
