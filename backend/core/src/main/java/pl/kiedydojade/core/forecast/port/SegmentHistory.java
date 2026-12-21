package pl.kiedydojade.core.forecast.port;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import pl.kiedydojade.domain.forecast.SegmentStats;
import pl.kiedydojade.domain.forecast.SegmentTraversal;

/** The measured crossings of road segments (all collected lines), as the segment model reads them. */
public interface SegmentHistory {
    /**
     * Typical crossing times from the service days {@code from} (inclusive) to {@code to} (exclusive): for every
     * segment one row per day group and half hour, per day group, per half hour and overall (see {@link SegmentStats}).
     */
    List<SegmentStats> typicalTimes(LocalDate from, LocalDate to);

    /**
     * The same rows as {@link #typicalTimes}, handed over one by one: the result has hundreds of thousands of rows
     * and the caller usually keeps only a compact copy, so it should never have to hold the whole list.
     */
    default void forEachTypicalTime(LocalDate from, LocalDate to, Consumer<SegmentStats> row) {
        typicalTimes(from, to).forEach(row);
    }

    /** The crossings that ended after {@code from} and at or before {@code to}. */
    List<SegmentTraversal> crossings(Instant from, Instant to);

    /** The feed's kind of day ("PcS", "PtS", "SbS", "NdS") for the service day, if its timetable is stored. */
    Optional<String> dayType(LocalDate day);
}
