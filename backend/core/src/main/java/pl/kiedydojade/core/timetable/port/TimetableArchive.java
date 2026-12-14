package pl.kiedydojade.core.timetable.port;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.timetable.Trip;

/** Keeps the timetable of each service day, because the feed it comes from is replaced every night. */
public interface TimetableArchive {
    /**
     * Stores the trips of one service day. Trips of the same day and lines saved earlier are replaced: the
     * latest feed is the best knowledge of that day's timetable.
     */
    default void save(LocalDate serviceDate, Collection<Trip> trips) {
        save(serviceDate, trips, Map.of());
    }

    /**
     * As above, and the route shapes the trips use ({@code shapes} may hold more: only those the trips refer to are
     * kept). A shape is stored once, whichever day it came with; the latest one replaces an older one.
     */
    void save(LocalDate serviceDate, Collection<Trip> trips, Map<String, Polyline> shapes);
}
