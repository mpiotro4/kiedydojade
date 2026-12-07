package pl.kiedydojade.domain.port;

import java.time.LocalDate;
import java.util.Collection;
import pl.kiedydojade.domain.model.Trip;

/** Keeps the timetable of each service day, because the feed it comes from is replaced every night. */
public interface TimetableArchive {
    /**
     * Stores the trips of one service day. Trips of the same day and lines saved earlier are replaced: the
     * latest feed is the best knowledge of that day's timetable.
     */
    void save(LocalDate serviceDate, Collection<Trip> trips);
}
