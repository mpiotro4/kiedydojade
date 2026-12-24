package pl.kiedydojade.adapter.db.heatmap;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.postgresql.PGStatement;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import pl.kiedydojade.core.heatmap.port.SegmentHeatStore;
import pl.kiedydojade.domain.heatmap.HeatFilter;
import pl.kiedydojade.domain.heatmap.SegmentHeat;

/**
 * Pools the stored crossings ({@code segment_crossings}, V10, filled by {@link JdbcSegmentCrossings}) per segment:
 * the figures of the chosen half hours and, over the same days and lines, of the whole day (the reference).
 * Half hours and day groups as in {@code JdbcSegmentHistory}: the local half hour the crossing started in, the feed's
 * kind of day.
 *
 * <p>The database only reads the days' rows; the percentiles are computed here. Sorting millions of crossings in the
 * database, on the server's small memory, took longer than a page query may run.
 */
public final class JdbcSegmentHeat implements SegmentHeatStore {
    private static final int FETCH_ROWS = 2_000;

    private final JdbcTemplate jdbc;

    public JdbcSegmentHeat(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** One at a time: the crossings of a long window take tens of megabytes while they are pooled. */
    @Override
    public synchronized List<SegmentHeat> heat(HeatFilter f) {
        String days = f.dayGroup() == null ? "" : switch (f.dayGroup()) {
            case "saturday" -> " AND day_type = 'SbS'";
            case "sunday" -> " AND day_type = 'NdS'";
            case "weekday" -> " AND day_type NOT IN ('SbS', 'NdS')";
            default -> throw new IllegalArgumentException("unknown day group: " + f.dayGroup());
        };
        String line = f.line() == null ? "" : " AND line = ?";
        String select = """
                SELECT from_stop, to_stop, slots, travel_s, scheduled_s
                FROM segment_crossings
                WHERE service_date >= ? AND service_date < ?%s%s""".formatted(days, line);
        return jdbc.execute((ConnectionCallback<List<SegmentHeat>>) c -> pool(c, select, f));
    }

    private static List<SegmentHeat> pool(Connection c, String select, HeatFilter f) throws SQLException {
        Map<Segment, Crossings> segments = new LinkedHashMap<>();
        boolean autoCommit = c.getAutoCommit();
        c.setAutoCommit(false);     // PostgreSQL streams the rows only inside a transaction
        try (PreparedStatement q = c.prepareStatement(select)) {
            q.setFetchSize(FETCH_ROWS);
            // binary arrays: reading them as text took twice as long
            q.unwrap(PGStatement.class).setPrepareThreshold(-1);
            q.setObject(1, f.from());
            q.setObject(2, f.to());
            if (f.line() != null) {
                q.setString(3, f.line());
            }
            try (ResultSet rs = q.executeQuery()) {
                while (rs.next()) {
                    segments.computeIfAbsent(new Segment(rs.getString(1), rs.getString(2)), k -> new Crossings())
                            .add(numbers(rs, 3), numbers(rs, 4), numbers(rs, 5), f);
                }
            }
        } finally {
            c.rollback();
            c.setAutoCommit(autoCommit);
        }
        List<SegmentHeat> heat = new ArrayList<>();
        segments.forEach((segment, x) -> {
            if (x.window.size() > 0) {
                heat.add(new SegmentHeat(segment.from(), segment.to(), x.window.size(), x.window.percentile(0.5),
                        x.window.percentile(0.1), x.window.percentile(0.9),
                        x.scheduled.size() == 0 ? null : x.scheduled.percentile(0.5), x.day.percentile(0.5),
                        x.day.size()));
            }
        });
        return heat;
    }

    private static Number[] numbers(ResultSet rs, int column) throws SQLException {
        return (Number[]) rs.getArray(column).getArray();
    }

    private record Segment(String from, String to) {}

    private static final class Crossings {
        private final Seconds window = new Seconds();
        private final Seconds scheduled = new Seconds();
        private final Seconds day = new Seconds();

        void add(Number[] slots, Number[] travel, Number[] timetable, HeatFilter f) {
            for (int i = 0; i < slots.length; i++) {
                short took = travel[i].shortValue();
                day.add(took);
                int slot = slots[i].intValue();
                if (slot >= f.slotFrom() && slot < f.slotTo()) {
                    window.add(took);
                    if (timetable[i].shortValue() > 0) {
                        scheduled.add(timetable[i].shortValue());
                    }
                }
            }
        }
    }
}
