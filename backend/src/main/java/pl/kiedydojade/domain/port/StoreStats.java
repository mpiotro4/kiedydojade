package pl.kiedydojade.domain.port;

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
                 List<LocalDate> timetableDays) {}

    Stats read(LocalDate today);
}
