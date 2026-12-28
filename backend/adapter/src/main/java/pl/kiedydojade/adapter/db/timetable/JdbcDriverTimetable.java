package pl.kiedydojade.adapter.db.timetable;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import pl.kiedydojade.adapter.db.ShapeCodec;
import pl.kiedydojade.core.driver.port.DriverTimetable;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.timetable.Trip;

/** The driver app's queries over {@code timetable_*}. */
public final class JdbcDriverTimetable implements DriverTimetable {
    private final JdbcClient sql;

    public JdbcDriverTimetable(JdbcTemplate jdbc) {
        this.sql = JdbcClient.create(jdbc);
    }

    @Override
    public List<Brigade> brigades(String line, LocalDate day) {
        return sql.sql("""
                SELECT t.brigade, MIN(s.departure) AS starts, MAX(s.arrival) AS ends, COUNT(DISTINCT t.trip_id) AS trips
                FROM timetable_trips t
                JOIN timetable_stop_times s ON s.service_date = t.service_date AND s.trip_id = t.trip_id
                WHERE t.service_date = :day AND t.line = :line
                GROUP BY t.brigade ORDER BY t.brigade""")
                .param("day", day).param("line", line)
                .query((rs, i) -> new Brigade(rs.getString("brigade"), rs.getTimestamp("starts").toInstant(),
                        rs.getTimestamp("ends").toInstant(), rs.getInt("trips")))
                .list();
    }

    @Override
    public Timetable day(String line, String brigade, LocalDate day) {
        Map<String, List<StopTime>> stops = new HashMap<>();
        sql.sql("""
                SELECT s.trip_id, s.seq, s.stop_id, s.stop_name, s.stop_lat, s.stop_lon, s.arrival, s.departure,
                       s.along_m, s.request_stop
                FROM timetable_trips t
                JOIN timetable_stop_times s ON s.service_date = t.service_date AND s.trip_id = t.trip_id
                WHERE t.service_date = :day AND t.line = :line AND t.brigade = :brigade ORDER BY s.trip_id, s.seq""")
                .param("day", day).param("line", line).param("brigade", brigade)
                .query(rs -> {
                    stops.computeIfAbsent(rs.getString("trip_id"), k -> new ArrayList<>()).add(new StopTime(
                            rs.getInt("seq"), rs.getString("stop_id"), rs.getString("stop_name"), rs.getDouble("stop_lat"),
                            rs.getDouble("stop_lon"), rs.getTimestamp("arrival").toInstant(),
                            rs.getTimestamp("departure").toInstant(), rs.getDouble("along_m"),
                            rs.getBoolean("request_stop")));
                });
        List<Trip> trips = sql.sql("""
                SELECT trip_id, service_id, direction_id, headsign, variant, shape_id FROM timetable_trips
                WHERE service_date = :day AND line = :line AND brigade = :brigade ORDER BY trip_id""")
                .param("day", day).param("line", line).param("brigade", brigade)
                .query((rs, i) -> new Trip(rs.getString("trip_id"), line, day, rs.getString("service_id"), brigade,
                        rs.getString("direction_id"), rs.getString("headsign"), rs.getString("variant"),
                        rs.getString("shape_id"), stops.getOrDefault(rs.getString("trip_id"), List.of())))
                .list().stream().filter(t -> t.stops().size() >= 2).toList();

        Map<String, Polyline> shapes = new LinkedHashMap<>();
        if (!trips.isEmpty()) {
            sql.sql("SELECT shape_id, points::text AS points FROM timetable_shapes WHERE shape_id IN (:ids)")
                    .param("ids", trips.stream().map(Trip::shapeId).distinct().toList())
                    .query(rs -> {
                        shapes.put(rs.getString("shape_id"), ShapeCodec.decode(rs.getString("points")));
                    });
        }
        // no saved shape: a line through the stops of the longest trip that uses it
        Map<String, List<StopTime>> longest = new HashMap<>();
        for (Trip t : trips) {
            if (!shapes.containsKey(t.shapeId())) {
                longest.merge(t.shapeId(), t.stops(), (a, b) -> a.size() >= b.size() ? a : b);
            }
        }
        longest.forEach((id, st) -> {
            Polyline through = JdbcArchivedTimetable.throughStops(st);
            if (through != null) {
                shapes.put(id, through);
            }
        });
        return new Timetable(trips.stream().filter(t -> shapes.containsKey(t.shapeId())).toList(), shapes);
    }
}
