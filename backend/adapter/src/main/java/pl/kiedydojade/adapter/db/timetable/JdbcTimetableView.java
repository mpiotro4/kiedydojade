package pl.kiedydojade.adapter.db.timetable;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.timetable.ScheduleView;
import pl.kiedydojade.core.timetable.port.TimetableView;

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
                       sp.actual, sp.delay_min, sp.method, sp.vehicle,
                       f.predicted, f.p10, f.p90, f.model,
                       g.stop_name AS start_name, g.delay_min AS start_delay, g.whole AS start_whole
                FROM timetable_trips t
                JOIN timetable_stop_times s ON s.service_date = t.service_date AND s.trip_id = t.trip_id
                LEFT JOIN stop_passages sp ON sp.service_date = s.service_date AND sp.trip_id = s.trip_id
                                          AND sp.seq = s.seq
                LEFT JOIN LATERAL (SELECT predicted, p10, p90, model_version AS model FROM forecasts x
                                   WHERE x.service_date = sp.service_date AND x.trip_id = sp.trip_id AND x.seq = sp.seq
                                   ORDER BY abs(extract(epoch FROM (sp.actual - interval '15 minutes' - x.issued_at)))
                                   LIMIT 1) f ON true
                LEFT JOIN LATERAL (SELECT y.delay_min, z.stop_name,
                                          y.seq = (SELECT MIN(e.seq) FROM timetable_stop_times e
                                                   WHERE e.service_date = y.service_date AND e.trip_id = y.trip_id) AS whole
                                   FROM stop_passages y
                                   JOIN timetable_stop_times z ON z.service_date = y.service_date
                                        AND z.trip_id = y.trip_id AND z.seq = y.seq
                                   WHERE y.service_date = sp.service_date AND y.trip_id = sp.trip_id AND y.seq < sp.seq
                                   ORDER BY y.seq LIMIT 1) g ON true
                WHERE t.service_date = :day AND t.line = :line AND t.direction_id = :dir AND s.stop_id = :stop
                ORDER BY scheduled, t.trip_id""")
                .param("day", day).param("line", line).param("dir", directionId).param("stop", stopId)
                .query((rs, i) -> new ScheduleView.Arrival(rs.getString("trip_id"), rs.getString("brigade"),
                        rs.getString("headsign"), rs.getString("variant"), rs.getInt("seq"),
                        rs.getTimestamp("scheduled").toInstant(), instant(rs.getTimestamp("actual")),
                        rs.getObject("delay_min") == null ? null : rs.getDouble("delay_min"), rs.getString("method"),
                        rs.getString("vehicle"), rs.getTimestamp("predicted") == null ? null
                        : new Forecast(rs.getTimestamp("predicted").toInstant(), instant(rs.getTimestamp("p10")),
                                instant(rs.getTimestamp("p90")), rs.getString("model")),
                        rs.getString("start_name") == null ? null : new ScheduleView.Start(rs.getString("start_name"),
                                rs.getDouble("start_delay"), rs.getBoolean("start_whole"))))
                .list();
    }

    private static java.time.Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
