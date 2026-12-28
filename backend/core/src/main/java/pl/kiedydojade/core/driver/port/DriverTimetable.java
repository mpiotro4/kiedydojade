package pl.kiedydojade.core.driver.port;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import pl.kiedydojade.domain.timetable.Timetable;

/** The stored timetable of a service day, read by brigade: what a driver's whole day consists of. */
public interface DriverTimetable {
    /** A brigade's day in short: from its first departure to its last arrival. */
    record Brigade(String brigade, Instant start, Instant end, int trips) {}

    /** The line's brigades on that service day, by number; empty if no timetable is stored for the day. */
    List<Brigade> brigades(String line, LocalDate day);

    /**
     * The brigade's trips of that service day with the shapes they use; empty if there is no such brigade. A trip
     * whose shape was not saved gets a line through its stops.
     */
    Timetable day(String line, String brigade, LocalDate day);
}
