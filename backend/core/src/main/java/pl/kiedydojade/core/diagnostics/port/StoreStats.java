package pl.kiedydojade.core.diagnostics.port;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** What the database holds, in a few numbers: is it receiving data? */
public interface StoreStats {
    /**
     * {@code lastFetchedAt}: when the newest stored position was polled (null if none);
     * {@code positionsLastHour} / {@code vehiclesLastTenMin}: rows and distinct vehicles recently stored;
     * {@code passagesToday}: stop passages of the day; {@code timetableDays}: service days with a saved timetable.
     */
    record Stats(Instant lastFetchedAt, long positionsLastHour, long vehiclesLastTenMin, long passagesToday,
                 List<LocalDate> timetableDays, Storage storage) {}

    /** One table: {@code rows} is the planner's estimate (cheap, may lag behind), sizes include indexes in {@code totalBytes}. */
    record TableSize(String name, long rows, long totalBytes, long dataBytes) {}

    record DayCount(LocalDate day, long positions) {}

    /**
     * How full the database is: whole-database size, per table, the span of the stored positions and how many came
     * each of the latest days (local days, newest first).
     */
    record Storage(long databaseBytes, List<TableSize> tables, Instant oldestPosition, Instant newestPosition,
                   List<DayCount> positionsPerDay) {}

    Stats read(LocalDate today);
}
