package pl.kiedydojade.core.forecast;

import java.time.Instant;
import java.util.Optional;
import pl.kiedydojade.domain.Forecast;
import pl.kiedydojade.domain.TripSchedule;
import pl.kiedydojade.core.port.Forecaster;

/** Placeholder until the model of stage 3 exists: predicts nothing, so the pages show only schedule and measurements. */
public final class NoForecaster implements Forecaster {
    @Override
    public String version() {
        return "none";
    }

    @Override
    public Optional<Forecast> forecast(TripSchedule trip, int stopSeq, Instant asOf) {
        return Optional.empty();
    }
}
