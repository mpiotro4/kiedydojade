package pl.kiedydojade.core.forecast;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import pl.kiedydojade.domain.forecast.SegmentStats;
import pl.kiedydojade.domain.time.Times;

/**
 * Typical crossing times of the segments (the history the segment model reads), looked up at the finest level of detail that has enough crossings:
 * day group and half hour, then half hour of any day, then day group at any hour, then the segment overall.
 */
public final class SegmentBaseline {
    static final String WEEKDAY = "weekday";
    static final String SATURDAY = "saturday";
    static final String SUNDAY = "sunday";

    private static final int ANY_SLOT = 63;   // slot 0..47 fit in 6 bits; 63 stands for "any half hour"

    private final int minCrossings;
    private final Map<String, Integer> stopIds;   // each stop id once, as a small number inside the keys
    // one row per (segment, day group, slot) in parallel arrays, found through an open-addressing index: a few dozen
    // bytes a row instead of the several hundred a record with its own strings and a string key takes
    private final long[] keys;
    private final double[] median;
    private final double[] p10;
    private final double[] p90;
    private final int[] counts;
    private final int[] index;   // row number + 1 at the slot of the key's hash, 0 = free

    /** Collects rows one by one (e.g. straight from a query), so the whole list never has to exist at once. */
    public static final class Builder {
        private final int minCrossings;
        private final Map<String, Integer> stopIds = new HashMap<>();
        private long[] keys = new long[1024];
        private double[] median = new double[1024];
        private double[] p10 = new double[1024];
        private double[] p90 = new double[1024];
        private int[] counts = new int[1024];
        private int size;

        public Builder(int minCrossings) {
            this.minCrossings = minCrossings;
        }

        /** Rows with fewer crossings than the minimum are never used by a lookup, so they are not kept. */
        public void add(SegmentStats r) {
            if (r.count() < minCrossings) {
                return;
            }
            if (size == keys.length) {
                int n = size * 2;
                keys = Arrays.copyOf(keys, n);
                median = Arrays.copyOf(median, n);
                p10 = Arrays.copyOf(p10, n);
                p90 = Arrays.copyOf(p90, n);
                counts = Arrays.copyOf(counts, n);
            }
            keys[size] = key(id(r.fromStop()), id(r.toStop()), groupCode(r.dayGroup()), r.slot());
            median[size] = r.medianS();
            p10[size] = r.p10S();
            p90[size] = r.p90S();
            counts[size] = r.count();
            size++;
        }

        public SegmentBaseline build() {
            return new SegmentBaseline(this);
        }

        private int id(String stop) {
            Integer id = stopIds.get(stop);
            if (id == null) {
                id = stopIds.size();
                stopIds.put(stop, id);
            }
            return id;
        }
    }

    public SegmentBaseline(List<SegmentStats> rows, int minCrossings) {
        this(fill(rows, minCrossings));
    }

    private static Builder fill(List<SegmentStats> rows, int minCrossings) {
        var b = new Builder(minCrossings);
        rows.forEach(b::add);
        return b;
    }

    private SegmentBaseline(Builder b) {
        this.minCrossings = b.minCrossings;
        this.stopIds = b.stopIds;
        this.keys = Arrays.copyOf(b.keys, b.size);
        this.median = Arrays.copyOf(b.median, b.size);
        this.p10 = Arrays.copyOf(b.p10, b.size);
        this.p90 = Arrays.copyOf(b.p90, b.size);
        this.counts = Arrays.copyOf(b.counts, b.size);
        int capacity = Integer.highestOneBit(Math.max(4, b.size) * 2 - 1) * 2;
        this.index = new int[capacity];
        for (int row = 0; row < b.size; row++) {   // a later row with the same key replaces the earlier one
            int at = slotOf(keys[row], capacity);
            while (index[at] != 0 && keys[index[at] - 1] != keys[row]) {
                at = (at + 1) & (capacity - 1);
            }
            index[at] = row + 1;
        }
    }

    public Optional<SegmentStats> lookup(String from, String to, String dayGroup, Instant at) {
        Integer f = stopIds.get(from);
        Integer t = stopIds.get(to);
        if (f == null || t == null) {
            return Optional.empty();
        }
        int slot = slot(at);
        int group = groupCode(dayGroup);
        for (int level = 0; level < 4; level++) {   // finest level first
            boolean withGroup = level == 0 || level == 2;
            boolean withSlot = level < 2;
            int row = find(key(f, t, withGroup ? group : 0, withSlot ? slot : null));
            if (row >= 0 && counts[row] >= minCrossings) {
                return Optional.of(new SegmentStats(from, to, withGroup ? dayGroup : null, withSlot ? slot : null,
                        median[row], p10[row], p90[row], counts[row]));
            }
        }
        return Optional.empty();
    }

    public boolean isEmpty() {
        return keys.length == 0;
    }

    private int find(long key) {
        int mask = index.length - 1;
        for (int at = slotOf(key, index.length); index[at] != 0; at = (at + 1) & mask) {
            if (keys[index[at] - 1] == key) {
                return index[at] - 1;
            }
        }
        return -1;
    }

    private static int slotOf(long key, int capacity) {
        long h = key * 0x9E3779B97F4A7C15L;
        return (int) (h >>> 40) & (capacity - 1);
    }

    private static int groupCode(String dayGroup) {
        return dayGroup == null ? 0 : switch (dayGroup) {
            case WEEKDAY -> 1;
            case SATURDAY -> 2;
            case SUNDAY -> 3;
            default -> 0;
        };
    }

    private static long key(int from, int to, int group, Integer slot) {
        return (((((long) from << 24) | to) << 3 | group) << 6) | (slot == null ? ANY_SLOT : slot);
    }

    /** The half hour of the local day, 0 to 47. */
    public static int slot(Instant at) {
        ZonedDateTime local = Times.local(at);
        return local.getHour() * 2 + local.getMinute() / 30;
    }

    /** The feed's kind of day as a day group; without it (timetable not stored), the day of the week decides. */
    public static String dayGroup(Optional<String> dayType, LocalDate day) {
        if (dayType.isPresent() && !dayType.get().isEmpty()) {
            return switch (dayType.get()) {
                case "SbS" -> SATURDAY;
                case "NdS" -> SUNDAY;
                default -> WEEKDAY;
            };
        }
        DayOfWeek d = day.getDayOfWeek();
        return d == DayOfWeek.SATURDAY ? SATURDAY : d == DayOfWeek.SUNDAY ? SUNDAY : WEEKDAY;
    }
}
