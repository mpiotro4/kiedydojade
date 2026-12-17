package pl.kiedydojade.core.forecast.port;

import java.time.LocalDate;
import java.util.List;
import pl.kiedydojade.domain.forecast.IssuedForecast;

/** Where the issued forecasts are kept, to compare them with what happened. */
public interface ForecastStore {
    void save(List<IssuedForecast> forecasts);

    /** The forecasts issued for one trip of one service day, by stop, then oldest first. */
    List<IssuedForecast> ofTrip(LocalDate serviceDate, String tripId);
}
