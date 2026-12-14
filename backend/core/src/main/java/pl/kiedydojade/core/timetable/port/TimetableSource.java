package pl.kiedydojade.core.timetable.port;

import java.time.LocalDate;
import pl.kiedydojade.domain.timetable.Timetable;

/** Where the timetable comes from: GTFS files now, a daily copy in the database later. */
public interface TimetableSource {
    /** Trips of the configured lines for one service day, plus the previous day's trips that run past midnight. */
    Timetable forDay(LocalDate day);
}
