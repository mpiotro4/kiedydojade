package pl.kiedydojade.core.forecast.port;

import java.util.List;
import pl.kiedydojade.domain.forecast.IssuedForecast;

/** Where the issued forecasts are kept, to compare them with what happened. */
public interface ForecastStore {
    void save(List<IssuedForecast> forecasts);
}
