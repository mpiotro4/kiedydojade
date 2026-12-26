package pl.kiedydojade.adapter.db.heatmap;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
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
 * database, on the server's small memory, took longer than a page query may run. Reading them is the slow part, so the
 * crossings of the last few periods stay here (five bytes each) and another choice of hours does not read them again.
 */
public final class JdbcSegmentHeat implements SegmentHeatStore {
    private static final int FETCH_ROWS = 2_000;
    /** how long read crossings are used before they are read again */
    static final Duration KEEP_FOR = Duration.ofMinutes(15);
    /** all periods kept together, about 150 MB; a usual four weeks of all lines is about 10 million */
    private static final long KEPT_CROSSINGS = 30_000_000;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    /** least recently used first; guarded by itself */
    private final LinkedHashMap<Period, Pool> kept = new LinkedHashMap<>(16, 0.75f, true);
    /** one read at a time: the crossings of a long period take a lot of memory while they are read */
    private final Object reading = new Object();

    public JdbcSegmentHeat(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public List<SegmentHeat> heat(HeatFilter f) {
        Period period = Period.of(f);
        Pool pool = kept(period);
        if (pool == null) {
            synchronized (reading) {
                pool = kept(period);     // read by the request this one waited for
                if (pool == null) {
                    pool = read(period);
                }
            }
        }
        return pool.heat(f.slotFrom(), f.slotTo());
    }

    @Override
    public List<SegmentHeat> fresh(HeatFilter f) {
        Pool pool;
        synchronized (reading) {
            pool = read(Period.of(f));
        }
        return pool.heat(f.slotFrom(), f.slotTo());
    }

    private Pool kept(Period period) {
        synchronized (kept) {
            Pool pool = kept.get(period);
            return pool != null && clock.instant().isBefore(pool.until) ? pool : null;
        }
    }

    private Pool read(Period p) {
        String days = p.dayGroup() == null ? "" : switch (p.dayGroup()) {
            case "saturday" -> " AND day_type = 'SbS'";
            case "sunday" -> " AND day_type = 'NdS'";
            case "weekday" -> " AND day_type NOT IN ('SbS', 'NdS')";
            default -> throw new IllegalArgumentException("unknown day group: " + p.dayGroup());
        };
        String line = p.line() == null ? "" : " AND line = ?";
        String select = """
                SELECT from_stop, to_stop, slots, travel_s, scheduled_s
                FROM segment_crossings
                WHERE service_date >= ? AND service_date < ?%s%s""".formatted(days, line);
        Instant until = clock.instant().plus(KEEP_FOR);
        synchronized (kept) {
            kept.remove(p);     // the old copy can be freed while the new one is read
            kept.values().removeIf(old -> !clock.instant().isBefore(old.until));
        }
        Pool pool = jdbc.execute((ConnectionCallback<Pool>) c -> read(c, select, p, until));
        synchronized (kept) {
            kept.put(p, pool);
            long crossings = kept.values().stream().mapToLong(x -> x.crossings).sum();
            for (Iterator<Pool> eldest = kept.values().iterator(); crossings > KEPT_CROSSINGS; ) {
                crossings -= eldest.next().crossings;
                eldest.remove();
            }
        }
        return pool;
    }

    private static Pool read(Connection c, String select, Period p, Instant until) throws SQLException {
        Map<Segment, Crossings> segments = new LinkedHashMap<>();
        boolean autoCommit = c.getAutoCommit();
        c.setAutoCommit(false);     // PostgreSQL streams the rows only inside a transaction
        try (PreparedStatement q = c.prepareStatement(select)) {
            q.setFetchSize(FETCH_ROWS);
            // binary arrays: reading them as text took twice as long
            q.unwrap(PGStatement.class).setPrepareThreshold(-1);
            q.setObject(1, p.from());
            q.setObject(2, p.to());
            if (p.line() != null) {
                q.setString(3, p.line());
            }
            try (ResultSet rs = q.executeQuery()) {
                while (rs.next()) {
                    segments.computeIfAbsent(new Segment(rs.getString(1), rs.getString(2)), k -> new Crossings())
                            .add(numbers(rs, 3), numbers(rs, 4), numbers(rs, 5));
                }
            }
        } finally {
            c.rollback();
            c.setAutoCommit(autoCommit);
        }
        long crossings = 0;
        for (Crossings x : segments.values()) {
            x.complete();
            crossings += x.size;
        }
        return new Pool(segments, crossings, until);
    }

    private static Number[] numbers(ResultSet rs, int column) throws SQLException {
        return (Number[]) rs.getArray(column).getArray();
    }

    /** What has to be read from the database: a filter without its hours. */
    private record Period(LocalDate from, LocalDate to, String dayGroup, String line) {
        static Period of(HeatFilter f) {
            return new Period(f.from(), f.to(), f.dayGroup(), f.line());
        }
    }

    private record Segment(String from, String to) {}

    /** A period's crossings; not changed once read, so any number of requests may use it at once. */
    private record Pool(Map<Segment, Crossings> segments, long crossings, Instant until) {
        List<SegmentHeat> heat(int slotFrom, int slotTo) {
            List<SegmentHeat> heat = new ArrayList<>();
            segments.forEach((segment, x) -> {
                Seconds window = new Seconds();
                Seconds scheduled = new Seconds();
                for (int i = 0; i < x.size; i++) {
                    if (x.slot[i] >= slotFrom && x.slot[i] < slotTo) {
                        window.add(x.travel[i]);
                        if (x.timetable[i] > 0) {
                            scheduled.add(x.timetable[i]);
                        }
                    }
                }
                if (window.size() > 0) {
                    heat.add(new SegmentHeat(segment.from(), segment.to(), window.size(), window.percentile(0.5),
                            window.percentile(0.1), window.percentile(0.9),
                            scheduled.size() == 0 ? null : scheduled.percentile(0.5), x.typical, x.size));
                }
            });
            return heat;
        }
    }

    /** One segment's crossings, side by side in three arrays, and the median of them all. */
    private static final class Crossings {
        private byte[] slot = new byte[8];
        private short[] travel = new short[8];
        private short[] timetable = new short[8];
        private int size;
        private double typical;

        void add(Number[] slots, Number[] took, Number[] scheduled) {
            if (size + slots.length > slot.length) {
                resize(Math.max(size + slots.length, size + (size >> 1)));
            }
            for (int i = 0; i < slots.length; i++, size++) {
                slot[size] = slots[i].byteValue();
                travel[size] = took[i].shortValue();
                timetable[size] = scheduled[i].shortValue();
            }
        }

        /** after the last row: drops the spare room and works out the all-day median */
        void complete() {
            resize(size);
            Seconds day = new Seconds();
            for (short s : travel) {
                day.add(s);
            }
            typical = size == 0 ? 0 : day.percentile(0.5);
        }

        private void resize(int length) {
            slot = Arrays.copyOf(slot, length);
            travel = Arrays.copyOf(travel, length);
            timetable = Arrays.copyOf(timetable, length);
        }
    }
}
