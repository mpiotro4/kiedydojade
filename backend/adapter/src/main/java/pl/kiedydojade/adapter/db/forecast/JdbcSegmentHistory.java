package pl.kiedydojade.adapter.db.forecast;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import pl.kiedydojade.core.forecast.port.SegmentHistory;
import pl.kiedydojade.domain.forecast.SegmentStats;
import pl.kiedydojade.domain.forecast.SegmentTraversal;
import pl.kiedydojade.domain.time.Times;

/** Reads the {@code segment_traversals} view (V7); every figure is computed from {@code stop_passages} when asked. */
public final class JdbcSegmentHistory implements SegmentHistory {
    private final JdbcClient sql;

    public JdbcSegmentHistory(JdbcTemplate jdbc) {
        this.sql = JdbcClient.create(jdbc);
    }

    @Override
    public List<SegmentStats> typicalTimes(LocalDate from, LocalDate to) {
        var rows = new java.util.ArrayList<SegmentStats>();
        forEachTypicalTime(from, to, rows::add);
        return rows;
    }

    @Override
    public void forEachTypicalTime(LocalDate from, LocalDate to, java.util.function.Consumer<SegmentStats> row) {
        // one pass, four levels of detail; GROUPING SETS leaves the columns a level pools over as NULL
        return sql.sql("""
                WITH t AS (
                    SELECT from_stop, to_stop, travel_s,
                           CASE day_type WHEN 'SbS' THEN 'saturday' WHEN 'NdS' THEN 'sunday' ELSE 'weekday' END AS day_group,
                           (extract(hour FROM started_at AT TIME ZONE 'Europe/Warsaw') * 2
                            + floor(extract(minute FROM started_at AT TIME ZONE 'Europe/Warsaw') / 30))::int AS slot
                    FROM segment_traversals
                    WHERE service_date >= :from AND service_date < :to AND day_type <> '' AND travel_s > 0
                )
                SELECT from_stop, to_stop, day_group, slot,
                       percentile_cont(0.5) WITHIN GROUP (ORDER BY travel_s) AS median_s,
                       percentile_cont(0.1) WITHIN GROUP (ORDER BY travel_s) AS p10_s,
                       percentile_cont(0.9) WITHIN GROUP (ORDER BY travel_s) AS p90_s,
                       count(*) AS n
                FROM t
                GROUP BY GROUPING SETS ((from_stop, to_stop, day_group, slot), (from_stop, to_stop, slot),
                                        (from_stop, to_stop, day_group), (from_stop, to_stop))""")
                .param("from", from).param("to", to)
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    row.accept(new SegmentStats(rs.getString("from_stop"), rs.getString("to_stop"),
                            rs.getString("day_group"), (Integer) rs.getObject("slot"), rs.getDouble("median_s"),
                            rs.getDouble("p10_s"), rs.getDouble("p90_s"), rs.getInt("n")));
                });
    }

    @Override
    public List<SegmentTraversal> crossings(Instant from, Instant to) {
        // the service day can start the evening before (trips after midnight), hence the extra day back
        LocalDate first = Times.local(from).toLocalDate().minusDays(1);
        LocalDate last = Times.local(to).toLocalDate();
        return sql.sql("""
                SELECT from_stop, to_stop, line, started_at, ended_at
                FROM segment_traversals
                WHERE service_date BETWEEN :first AND :last AND ended_at > :from AND ended_at <= :to
                  AND travel_s > 0""")
                .param("first", first).param("last", last)
                .param("from", Timestamp.from(from)).param("to", Timestamp.from(to))
                .query((rs, n) -> new SegmentTraversal(rs.getString("from_stop"), rs.getString("to_stop"),
                        rs.getString("line"), rs.getTimestamp("started_at").toInstant(),
                        rs.getTimestamp("ended_at").toInstant()))
                .list();
    }

    @Override
    public Optional<String> dayType(LocalDate day) {
        return sql.sql("""
                SELECT split_part(service_id, ':', 2) FROM timetable_trips
                WHERE service_date = :day AND service_id <> '' LIMIT 1""")
                .param("day", day).query(String.class).optional();
    }
}
