package pl.kiedydojade.core.forecast.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.forecast.port.ForecastStore;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.domain.forecast.IssuedForecast;
import pl.kiedydojade.domain.timetable.TripSchedule;

/**
 * Keeps the forecasts the system issues, so that after the bus has passed a stop the forecast can be compared with
 * what happened. Not every forecast of every moment: each run (every {@code interval}) forecasts the stops ahead of
 * every vehicle that is on a trip, and keeps only those whose arrival is about one of the {@code horizonsMin} away
 * (within half an interval of it), so a stop gets about one forecast per horizon.
 */
@Service
public class ForecastRecordingService {
    private final LiveTracking tracking;
    private final Forecaster forecaster;
    private final ForecastStore store;
    private final Clock clock;
    private final KiedyProperties.Recording settings;

    @Autowired
    public ForecastRecordingService(LiveTracking tracking, Forecaster forecaster, ForecastStore store, Clock clock,
                                    KiedyProperties props) {
        this(tracking, forecaster, store, clock, props.forecastRecording());
    }

    ForecastRecordingService(LiveTracking tracking, Forecaster forecaster, ForecastStore store, Clock clock,
                             KiedyProperties.Recording settings) {
        this.tracking = tracking;
        this.forecaster = forecaster;
        this.store = store;
        this.clock = clock;
        this.settings = settings;
    }

    /** Forecasts and stores for the vehicles on a trip now; how many forecasts were stored. */
    public int record() {
        var trips = tracking.activeTrips().stream()
                .map(p -> new Active(p.trip().serviceDate(), p.schedule())).toList();
        return record(trips, clock.instant());
    }

    /** A trip a vehicle is on, with the service day it belongs to. */
    record Active(LocalDate serviceDate, TripSchedule trip) {}

    int record(List<Active> actives, Instant now) {
        List<IssuedForecast> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Active active : actives) {
            TripSchedule trip = active.trip();
            if (!seen.add(trip.tripId())) {
                continue;   // two vehicles matched to one trip: one forecast per stop is enough
            }
            for (TripSchedule.Stop s : trip.stops()) {
                if (s.actual() != null && !s.actual().isAfter(now)) {
                    continue;
                }
                forecaster.forecast(trip, s.seq(), now).filter(f -> atAHorizon(f.at(), now)).ifPresent(f ->
                        out.add(new IssuedForecast(now, active.serviceDate(), trip.tripId(), s.seq(), f.model(), f.at(),
                                f.p10(), f.p90())));
            }
        }
        if (!out.isEmpty()) {
            store.save(out);
        }
        return out.size();
    }

    private boolean atAHorizon(Instant at, Instant now) {
        double leadMin = Duration.between(now, at).toMillis() / 60_000.0;
        double half = settings.interval().toMillis() / 120_000.0;
        return settings.horizonsMin().stream().anyMatch(h -> leadMin >= h - half && leadMin < h + half);
    }
}
