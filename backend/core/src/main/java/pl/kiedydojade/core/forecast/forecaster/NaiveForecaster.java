package pl.kiedydojade.core.forecast.forecaster;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.timetable.TripSchedule;
import pl.kiedydojade.core.forecast.port.Forecaster;

/**
 * The baseline of stage 3: the bus keeps the delay it had at the last stop it was measured at. A bus ahead of
 * time is expected to wait for its scheduled time. Says nothing when the trip has no recent measurement (not started
 * yet, or the bus was lost), so the pages fall back to the timetable.
 *
 * <p>The range (p10 to p90) does not come from the model, which has no idea of its own spread, but from how far
 * keep-delay missed in the backtest ({@link pl.kiedydojade.core.forecast.ForecastEvaluation}, line 134, 8-14 Dec 2026, 11 076 passages): the mean
 * absolute error at the forecast's lead time (interpolated between the measured horizons), times
 * {@link #MAE_TO_P90}. For errors spread normally, MAE is 0.80 sigma and p90 is 1.28 sigma above the middle, so
 * the range is the middle 80%, comparable with the segment model's p10-p90. It is symmetric although keep-delay is
 * biased early (the bus tends to come later than said).
 */
public final class NaiveForecaster implements Forecaster {
    /** A delay measured longer ago than this is too old to carry forward. */
    public static final Duration MAX_AGE = Duration.ofMinutes(20);
    /** Lead time (minutes) and keep-delay's mean absolute error there (minutes), from the backtest. */
    static final double[] HORIZON_MIN = {5, 15, 30, 60};
    static final double[] MAE_MIN = {1.21, 2.30, 3.18, 3.41};
    /** p90 - middle = 1.28 sigma = 1.28 / 0.80 MAE for normally spread errors. */
    static final double MAE_TO_P90 = 1.6;

    @Override
    public String version() {
        return "naive-keep-delay-v1";
    }

    @Override
    public Optional<Forecast> forecast(TripSchedule trip, int stopSeq, Instant asOf) {
        TripSchedule.Stop target = null, last = null;
        for (TripSchedule.Stop s : trip.stops()) {
            if (s.seq() == stopSeq) {
                target = s;
                break;
            }
            if (s.actual() != null && s.delayMin() != null && !s.actual().isAfter(asOf)) {
                last = s;
            }
        }
        if (target == null || (target.actual() != null && !target.actual().isAfter(asOf)) || last == null
                || Duration.between(last.actual(), asOf).compareTo(MAX_AGE) > 0) {
            return Optional.empty();
        }
        Instant at = target.scheduled().plusMillis(Math.round(last.delayMin() * 60_000));
        if (at.isBefore(target.scheduled())) {
            at = target.scheduled();        // ahead of time: the bus waits at the stop
        }
        if (at.isBefore(asOf)) {
            at = asOf;                      // late and not there yet: not before now
        }
        long half = Math.round(halfRangeMin(Duration.between(asOf, at).toSeconds() / 60.0) * 60_000);
        return Optional.of(new Forecast(at, at.minusMillis(half), at.plusMillis(half), version()));
    }

    /** Half the p10-p90 range, in minutes, for a forecast {@code leadMin} minutes ahead. */
    static double halfRangeMin(double leadMin) {
        return MAE_TO_P90 * mae(leadMin);
    }

    private static double mae(double leadMin) {
        if (leadMin <= HORIZON_MIN[0]) {
            return MAE_MIN[0];
        }
        for (int i = 1; i < HORIZON_MIN.length; i++) {
            if (leadMin <= HORIZON_MIN[i]) {
                double k = (leadMin - HORIZON_MIN[i - 1]) / (HORIZON_MIN[i] - HORIZON_MIN[i - 1]);
                return MAE_MIN[i - 1] + k * (MAE_MIN[i] - MAE_MIN[i - 1]);
            }
        }
        return MAE_MIN[MAE_MIN.length - 1];
    }
}
