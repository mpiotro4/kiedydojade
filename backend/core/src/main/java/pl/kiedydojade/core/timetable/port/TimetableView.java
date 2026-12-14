package pl.kiedydojade.core.timetable.port;

import java.time.LocalDate;
import java.util.List;
import pl.kiedydojade.domain.timetable.ScheduleView;

/** The stored timetable of a service day, read as a board: by line, direction and stop. */
public interface TimetableView {
    /** The directions of the line on that day with their stops; empty if no timetable is stored for the day. */
    List<ScheduleView.Direction> directions(String line, LocalDate day);

    /** Every trip of the line and direction passing the stop that day, by time, with what was measured. */
    List<ScheduleView.Arrival> arrivals(String line, String directionId, String stopId, LocalDate day);
}
