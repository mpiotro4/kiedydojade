package pl.kiedydojade.adapter.db;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import pl.kiedydojade.domain.model.ScheduleView;
import pl.kiedydojade.domain.port.TimetableView;

/** The timetable page's queries over {@code timetable_*} and {@code stop_passages}. */
public final class JdbcTimetableView implements TimetableView {
    private final JdbcClient sql;

    public JdbcTimetableView(JdbcTemplate jdbc) {
        this.sql = JdbcClient.create(jdbc);
    }

    @Override
    public List<ScheduleView.Direction> directions(String line, LocalDate day) {
        record Head(String direction, String headsign, long n) {}
        // the usual headsign of each direction: the one most trips carry
        Map<String, String> headsigns = new LinkedHashMap<>();
        for (Head h : sql.sql("""
                SELECT direction_id, headsign, COUNT(*) AS n FROM timetable_trips
                WHERE service_date = :day AND line = :line
                GROUP BY direction_id, headsign ORDER BY direction_id, n DESC, headsign""")
                .param("day", day).param("line", line)
                .query((rs, i) -> new Head(rs.getString("direction_id"), rs.getString("headsign"), rs.getLong("n")))
                .list()) {
            headsigns.putIfAbsent(h.direction(), h.headsign());
        }
        List<ScheduleView.Direction> out = new ArrayList<>();
        for (var e : headsigns.entrySet()) {
            // stops in route order: by their average position in the trips (variants skip some stops)
            List<ScheduleView.Stop> stops = sql.sql("""
                    SELECT s.stop_id, s.stop_name, AVG(s.seq) AS pos
                    FROM timetable_trips t
                    JOIN timetable_stop_times s ON s.service_date = t.service_date AND s.trip_id = t.trip_id
                    WHERE t.service_date = :day AND t.line = :line AND t.direction_id = :dir
                    GROUP BY s.stop_id, s.stop_name ORDER BY pos, s.stop_name""")
                    .param("day", day).param("line", line).param("dir", e.getKey())
                    .query((rs, i) -> new ScheduleView.Stop(rs.getString("stop_id"), rs.getString("stop_name")))
                    .list();
            out.add(new ScheduleView.Direction(e.getKey(), e.getValue(), stops));
        }
        return out;
    }

    @Override
    public List<ScheduleView.Arrival> arrivals(String line, String directionId, String stopId, LocalDate day) {
        return sql.sql("""
                SELECT t.trip_id, t.brigade, t.headsign, t.variant, s.seq,
                       CASE WHEN s.seq = (SELECT MAX(e.seq) FROM timetable_stop_times e
                                          WHERE e.service_date = s.service_date AND e.trip_id = s.trip_id)
                            THEN s.arrival ELSE s.departure END AS scheduled,
                       s.arrival, s.departure,
                       s.seq = (SELECT MIN(e.seq) FROM timetable_stop_times e
                                WHERE e.service_date = s.service_date AND e.trip_id = s.trip_id) AS first_stop,
                       s.seq = (SELECT MAX(e.seq) FROM timetable_stop_times e
                                WHERE e.service_date = s.service_date AND e.trip_id = s.trip_id) AS last_stop,
                       sp.actual, sp.delay_min, sp.method
                FROM timetable_trips t
                JOIN timetable_stop_times s ON s.service_date = t.service_date AND s.trip_id = t.trip_id
                LEFT JOIN stop_passages sp ON sp.service_date = s.service_date AND sp.trip_id = s.trip_id
                                          AND sp.seq = s.seq
                WHERE t.service_date = :day AND t.line = :line AND t.direction_id = :dir AND s.stop_id = :stop
                ORDER BY scheduled, t.trip_id""")
                .param("day", day).param("line", line).param("dir", directionId).param("stop", stopId)
                .query((rs, i) -> new ScheduleView.Arrival(rs.getString("trip_id"), rs.getString("brigade"),
                        rs.getString("headsign"), rs.getString("variant"), rs.getInt("seq"),
                        rs.getTimestamp("scheduled").toInstant(), rs.getTimestamp("arrival").toInstant(),
                        rs.getTimestamp("departure").toInstant(), rs.getBoolean("first_stop"), rs.getBoolean("last_stop"),
                        instant(rs.getTimestamp("actual")),
                        rs.getObject("delay_min") == null ? null : rs.getDouble("delay_min"), rs.getString("method")))
                .list();
    }

    private static java.time.Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
