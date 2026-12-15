package pl.kiedydojade.core.forecast;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.timetable.TripSchedule;
import pl.kiedydojade.core.forecast.port.Forecaster;

/**
 * The baseline of stage 3: the bus keeps the delay it had at the last stop it was measured at. A bus ahead of
 * time is expected to wait for its scheduled time. No range (p10/p90): the model has no idea of its spread.
 * Says nothing when the trip has no recent measurement (not started yet, or the bus was lost), so the pages
 * fall back to the timetable.
 */
public final class NaiveForecaster implements Forecaster {
    /** A delay measured longer ago than this is too old to carry forward. */
    static final Duration MAX_AGE = Duration.ofMinutes(20);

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
        return Optional.of(new Forecast(at, null, null, version()));
    }
}
