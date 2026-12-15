package pl.kiedydojade.adapter.db.timetable;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import pl.kiedydojade.domain.timetable.Ride;
import pl.kiedydojade.core.planner.port.RideSearch;

/** Direct trips from A to B in the stored timetable ({@code timetable_*}). */
public final class JdbcRideSearch implements RideSearch {
    private final JdbcClient sql;

    public JdbcRideSearch(JdbcTemplate jdbc) {
        this.sql = JdbcClient.create(jdbc);
    }

    @Override
    public List<Ride> rides(String line, String fromName, String toName, LocalDate day, Instant after, int limit) {
        // the pole code is the last two digits of the stored name (see StopNames.base); a trip that passes a
        // name twice (a loop) counts with its shortest ride from A to B
        return sql.sql("""
                SELECT * FROM (
                    SELECT DISTINCT ON (t.service_date, t.trip_id)
                           t.trip_id, t.line, t.brigade, t.headsign, t.direction_id,
                           a.seq AS from_seq, a.stop_name AS from_stop, a.departure AS from_time,
                           b.seq AS to_seq, b.stop_name AS to_stop, b.arrival AS to_time
                    FROM timetable_trips t
                    JOIN timetable_stop_times a ON a.service_date = t.service_date AND a.trip_id = t.trip_id
                    JOIN timetable_stop_times b ON b.service_date = t.service_date AND b.trip_id = t.trip_id
                                               AND b.seq > a.seq
                    WHERE t.service_date BETWEEN :prev AND :day AND t.line = :line
                      AND btrim(regexp_replace(a.stop_name, '[[:space:]]+[0-9]{2}$', '')) = :from
                      AND btrim(regexp_replace(b.stop_name, '[[:space:]]+[0-9]{2}$', '')) = :to
                      AND a.departure >= :after
                    ORDER BY t.service_date, t.trip_id, b.seq - a.seq
                ) r
                ORDER BY from_time, trip_id
                LIMIT :limit""")
                .param("prev", day.minusDays(1)).param("day", day).param("line", line)
                .param("from", fromName).param("to", toName).param("after", Timestamp.from(after))
                .param("limit", limit)
                .query((rs, n) -> new Ride(rs.getString("trip_id"), rs.getString("line"), rs.getString("brigade"),
                        rs.getString("headsign"), rs.getString("direction_id"), rs.getInt("from_seq"),
                        rs.getString("from_stop"), rs.getTimestamp("from_time").toInstant(), rs.getInt("to_seq"),
                        rs.getString("to_stop"), rs.getTimestamp("to_time").toInstant()))
                .list();
    }
}
