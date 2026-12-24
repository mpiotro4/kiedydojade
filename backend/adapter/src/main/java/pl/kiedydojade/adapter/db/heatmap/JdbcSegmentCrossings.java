package pl.kiedydojade.adapter.db.heatmap;

import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import pl.kiedydojade.core.heatmap.port.SegmentCrossingStore;

/** Fills {@code segment_crossings} (V10) from the {@code segment_traversals} view, one service day per statement. */
public final class JdbcSegmentCrossings implements SegmentCrossingStore {
    private final JdbcClient sql;

    public JdbcSegmentCrossings(JdbcTemplate jdbc) {
        this.sql = JdbcClient.create(jdbc);
    }

    @Override
    public int refresh(LocalDate today) {
        // newest first: after a long backfill starts, the recent days are on the map soonest
        List<LocalDate> days = sql.sql("""
                SELECT d::date
                FROM generate_series((SELECT min(service_date) FROM stop_passages)::timestamp,
                                     CAST(:today AS timestamp), interval '1 day') AS d
                WHERE NOT EXISTS (SELECT 1 FROM segment_crossing_days c WHERE c.service_date = d::date AND c.complete)
                ORDER BY d DESC""")
                .param("today", today)
                .query((rs, n) -> rs.getObject(1, LocalDate.class))
                .list();
        for (LocalDate day : days) {
            build(day, day.isBefore(today.minusDays(1)));
        }
        return days.size();
    }

    /** One statement, so a reader sees either the day's old rows or its new ones. */
    private void build(LocalDate day, boolean complete) {
        sql.sql("""
                WITH gone AS (
                    DELETE FROM segment_crossings WHERE service_date = :day
                ), mark AS (
                    INSERT INTO segment_crossing_days (service_date, complete) VALUES (:day, :complete)
                    ON CONFLICT (service_date) DO UPDATE SET complete = excluded.complete, built_at = now()
                )
                INSERT INTO segment_crossings (service_date, line, day_type, from_stop, to_stop, slots, travel_s,
                                               scheduled_s)
                SELECT service_date, line, day_type, from_stop, to_stop,
                       array_agg((extract(hour FROM started_at AT TIME ZONE 'Europe/Warsaw') * 2
                                  + floor(extract(minute FROM started_at AT TIME ZONE 'Europe/Warsaw') / 30))::smallint),
                       array_agg(least(round(travel_s), 32767)::smallint),
                       array_agg(CASE WHEN scheduled_s > 0 THEN least(round(scheduled_s), 32767) ELSE 0 END::smallint)
                FROM segment_traversals
                WHERE service_date = :day AND day_type <> '' AND travel_s > 0
                GROUP BY service_date, line, day_type, from_stop, to_stop""")
                .param("day", day).param("complete", complete)
                .update();
    }
}
