package pl.kiedydojade.adapter.db.heatmap;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import pl.kiedydojade.core.heatmap.port.SegmentHeatStore;
import pl.kiedydojade.domain.heatmap.HeatFilter;
import pl.kiedydojade.domain.heatmap.SegmentHeat;

/**
 * Pools the {@code segment_traversals} view (V7) per segment in one pass: the figures of the chosen half hours and,
 * over the same days and lines, of the whole day (the reference). Half hours and day groups as in
 * {@code JdbcSegmentHistory}: the local half hour the crossing started in, the feed's kind of day.
 */
public final class JdbcSegmentHeat implements SegmentHeatStore {
    private static final String IN_WINDOW = "slot >= :slotFrom AND slot < :slotTo";

    private final JdbcClient sql;

    public JdbcSegmentHeat(JdbcTemplate jdbc) {
        this.sql = JdbcClient.create(jdbc);
    }

    @Override
    public List<SegmentHeat> heat(HeatFilter f) {
        String days = f.dayGroup() == null ? "" : switch (f.dayGroup()) {
            case "saturday" -> " AND day_type = 'SbS'";
            case "sunday" -> " AND day_type = 'NdS'";
            case "weekday" -> " AND day_type NOT IN ('SbS', 'NdS')";
            default -> throw new IllegalArgumentException("unknown day group: " + f.dayGroup());
        };
        String line = f.line() == null ? "" : " AND line = :line";
        var q = sql.sql("""
                WITH t AS (
                    SELECT from_stop, to_stop, travel_s, scheduled_s,
                           (extract(hour FROM started_at AT TIME ZONE 'Europe/Warsaw') * 2
                            + floor(extract(minute FROM started_at AT TIME ZONE 'Europe/Warsaw') / 30))::int AS slot
                    FROM segment_traversals
                    WHERE service_date >= :from AND service_date < :to AND day_type <> '' AND travel_s > 0%s%s
                )
                SELECT from_stop, to_stop,
                       count(*) FILTER (WHERE %3$s) AS n,
                       percentile_cont(0.5) WITHIN GROUP (ORDER BY travel_s) FILTER (WHERE %3$s) AS median_s,
                       percentile_cont(0.1) WITHIN GROUP (ORDER BY travel_s) FILTER (WHERE %3$s) AS p10_s,
                       percentile_cont(0.9) WITHIN GROUP (ORDER BY travel_s) FILTER (WHERE %3$s) AS p90_s,
                       percentile_cont(0.5) WITHIN GROUP (ORDER BY scheduled_s)
                           FILTER (WHERE %3$s AND scheduled_s > 0) AS scheduled_s,
                       percentile_cont(0.5) WITHIN GROUP (ORDER BY travel_s) AS typical_s,
                       count(*) AS typical_n
                FROM t
                GROUP BY from_stop, to_stop
                HAVING count(*) FILTER (WHERE %3$s) > 0""".formatted(days, line, IN_WINDOW))
                .param("from", f.from()).param("to", f.to())
                .param("slotFrom", f.slotFrom()).param("slotTo", f.slotTo());
        if (f.line() != null) {
            q = q.param("line", f.line());
        }
        return q.query((rs, n) -> new SegmentHeat(rs.getString("from_stop"), rs.getString("to_stop"), rs.getInt("n"),
                        rs.getDouble("median_s"), rs.getDouble("p10_s"), rs.getDouble("p90_s"),
                        (Double) rs.getObject("scheduled_s"), rs.getDouble("typical_s"), rs.getInt("typical_n")))
                .list();
    }
}
