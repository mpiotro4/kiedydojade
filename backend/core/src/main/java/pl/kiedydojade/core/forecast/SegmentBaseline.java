package pl.kiedydojade.core.forecast;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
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

    private final Map<String, SegmentStats> byKey = new HashMap<>();
    private final int minCrossings;

    public SegmentBaseline(List<SegmentStats> rows, int minCrossings) {
        this.minCrossings = minCrossings;
        for (var r : rows) {
            byKey.put(key(r.fromStop(), r.toStop(), r.dayGroup(), r.slot()), r);
        }
    }

    public Optional<SegmentStats> lookup(String from, String to, String dayGroup, Instant at) {
        Integer slot = slot(at);
        for (var k : List.of(key(from, to, dayGroup, slot), key(from, to, null, slot), key(from, to, dayGroup, null),
                key(from, to, null, null))) {
            SegmentStats s = byKey.get(k);
            if (s != null && s.count() >= minCrossings) {
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }

    public boolean isEmpty() {
        return byKey.isEmpty();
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

    private static String key(String from, String to, String dayGroup, Integer slot) {
        return from + '>' + to + '|' + dayGroup + '|' + slot;
    }
}
