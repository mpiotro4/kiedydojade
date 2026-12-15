package pl.kiedydojade.core.forecast.port;

import java.time.LocalDate;
import java.util.List;
import pl.kiedydojade.domain.timetable.TripSchedule;

/** What happened, for judging forecasts afterwards. */
public interface MeasuredTrips {
    /**
     * The trips of the service day that have at least one measured stop, each with its whole timetable and every
     * passage measured with a confirmed match ({@code actual} null where nothing confirmed was measured).
     */
    List<TripSchedule> ofDay(LocalDate day);
}
