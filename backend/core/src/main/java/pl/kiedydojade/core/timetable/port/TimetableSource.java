package pl.kiedydojade.core.timetable.port;

import java.time.LocalDate;
import pl.kiedydojade.domain.timetable.Timetable;

/** Where the timetable comes from: GTFS files now, a daily copy in the database later. */
public interface TimetableSource {
    /** Trips of the configured lines for one service day, plus the previous day's trips that run past midnight. */
    Timetable forDay(LocalDate day);

    /**
     * Only the trips of that service day, without the previous day's trips running past midnight. A source that can
     * skip loading the previous day should: saving the coming days reads each day on its own.
     */
    default Timetable ofDay(LocalDate day) {
        var tt = forDay(day);
        return new Timetable(tt.trips().stream().filter(t -> t.serviceDate().equals(day)).toList(), tt.shapes());
    }
}
