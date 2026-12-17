package pl.kiedydojade.core.forecast.forecaster;

import java.time.Instant;
import java.util.Optional;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.timetable.TripSchedule;

/** The timetable alone, as if nothing were measured: the reference every model has to beat. No range. */
public final class TimetableForecaster implements Forecaster {
    public static final String VERSION = "timetable";

    @Override
    public String version() {
        return VERSION;
    }

    @Override
    public Optional<Forecast> forecast(TripSchedule trip, int stopSeq, Instant asOf) {
        return trip.stops().stream().filter(s -> s.seq() == stopSeq).findFirst()
                .map(s -> new Forecast(s.scheduled(), null, null, VERSION));
    }
}
