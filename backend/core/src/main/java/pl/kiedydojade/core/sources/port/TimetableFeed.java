package pl.kiedydojade.core.sources.port;

import java.time.Instant;
import java.util.Optional;

/** Which timetable feed is in use, for the page's note about where the data comes from. */
public interface TimetableFeed {
    /**
     * {@code madeAt}: the publisher's own version stamp (Warsaw time), null when the feed carries none;
     * {@code fetchedAt}: when this copy was downloaded.
     */
    record Version(String madeAt, Instant fetchedAt) {}

    /** Empty when there is no feed on disk. */
    Optional<Version> version();
}
