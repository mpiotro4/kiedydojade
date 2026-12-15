package pl.kiedydojade.adapter.db.forecast;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import pl.kiedydojade.core.forecast.port.MeasuredTrips;
import pl.kiedydojade.domain.timetable.TripSchedule;

/** A day's stored timetable with every confirmed passage, for the backtest. */
public final class JdbcMeasuredTrips implements MeasuredTrips {
    private final JdbcClient sql;

    public JdbcMeasuredTrips(JdbcTemplate jdbc) {
        this.sql = JdbcClient.create(jdbc);
    }

    @Override
    public List<TripSchedule> ofDay(LocalDate day) {
        record Head(String tripId, String line, String headsign, String directionId, String brigade) {}
        Map<Head, List<TripSchedule.Stop>> trips = new LinkedHashMap<>();
        sql.sql("""
                SELECT t.trip_id, t.line, t.headsign, t.direction_id, t.brigade, s.seq, s.stop_id, s.stop_name,
                       s.request_stop, s.stop_lat, s.stop_lon, s.departure, sp.actual, sp.method, sp.delay_min
                FROM timetable_trips t
                JOIN timetable_stop_times s ON s.service_date = t.service_date AND s.trip_id = t.trip_id
                LEFT JOIN stop_passages sp ON sp.service_date = s.service_date AND sp.trip_id = s.trip_id
                                          AND sp.seq = s.seq AND sp.match_status = 'confirmed'
                WHERE t.service_date = :day
                  AND EXISTS (SELECT 1 FROM stop_passages x WHERE x.service_date = t.service_date
                                                              AND x.trip_id = t.trip_id AND x.match_status = 'confirmed')
                ORDER BY t.trip_id, s.seq""")
                .param("day", day)
                .query((RowCallbackHandler) rs -> {
                    var head = new Head(rs.getString("trip_id"), rs.getString("line"), rs.getString("headsign"),
                            rs.getString("direction_id"), rs.getString("brigade"));
                    Timestamp actual = rs.getTimestamp("actual");
                    trips.computeIfAbsent(head, h -> new ArrayList<>()).add(new TripSchedule.Stop(rs.getInt("seq"),
                            rs.getString("stop_id"), rs.getString("stop_name"), rs.getBoolean("request_stop"),
                            rs.getDouble("stop_lat"), rs.getDouble("stop_lon"), rs.getTimestamp("departure").toInstant(),
                            actual == null ? null : actual.toInstant(), rs.getString("method"),
                            rs.getObject("delay_min") == null ? null : rs.getDouble("delay_min")));
                });
        return trips.entrySet().stream().map(e -> new TripSchedule(e.getKey().tripId(), e.getKey().line(),
                e.getKey().headsign(), e.getKey().directionId(), e.getKey().brigade(), e.getValue())).toList();
    }
}
