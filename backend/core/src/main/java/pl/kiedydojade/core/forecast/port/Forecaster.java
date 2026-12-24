package pl.kiedydojade.core.forecast.port;

import java.time.Instant;
import java.util.Optional;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.timetable.TripSchedule;

/**
 * The seam for predictions: when will this trip be at that stop? The trip arrives with its timetable and with
 * what was measured by {@code asOf}; an implementation may use only what was known at {@code asOf} (history
 * from before it, never anything later), so that the same call can be made for a past moment and judged
 * afterwards. Any model (medians by hour, the previous bus, something with more parameters) is an
 * implementation of this; the pages and the API do not change.
 */
public interface Forecaster {
    /** Identifies the model in stored forecasts, e.g. "median-15min-v1". */
    String version();

    /** The forecast for the stop with GTFS sequence {@code stopSeq}, or empty if this model has none. */
    Optional<Forecast> forecast(TripSchedule trip, int stopSeq, Instant asOf);

    /**
     * Loads what forecasts of {@code at}'s day need, ahead of the first one, so that nobody waits for it. Nothing to
     * do for a model that loads nothing.
     */
    default void prepare(Instant at) {}
}
