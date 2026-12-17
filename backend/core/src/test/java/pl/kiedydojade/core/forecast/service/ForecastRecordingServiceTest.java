package pl.kiedydojade.core.forecast.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.forecast.port.ForecastStore;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.forecast.IssuedForecast;
import pl.kiedydojade.domain.timetable.TripSchedule;

class ForecastRecordingServiceTest {
    static final Instant NOW = Instant.parse("2026-12-07T09:00:00Z");
    static final LocalDate DAY = LocalDate.of(2026, 12, 7);

    /** Stops 1..5 that the bus reaches 0, 5, 12, 30 and 61 minutes from now; stop 1 is already passed. */
    static TripSchedule trip(String id) {
        int[] minutes = {0, 5, 12, 30, 61};
        List<TripSchedule.Stop> stops = new ArrayList<>();
        for (int i = 0; i < minutes.length; i++) {
            Instant at = NOW.plus(Duration.ofMinutes(minutes[i]));
            stops.add(new TripSchedule.Stop(i + 1, "s" + i, "S" + i, false, 52, 21, at, i == 0 ? NOW.minusSeconds(30) : null,
                    i == 0 ? "dwell" : null, null));
        }
        return new TripSchedule(id, "134", "X", "0", "1", stops);
    }

    static final Forecaster ON_SCHEDULE = new Forecaster() {
        @Override
        public String version() {
            return "test";
        }

        @Override
        public Optional<Forecast> forecast(TripSchedule trip, int stopSeq, Instant asOf) {
            Instant at = trip.stops().get(stopSeq - 1).scheduled();
            return Optional.of(new Forecast(at, at.minusSeconds(60), at.plusSeconds(120), "test"));
        }
    };

    static class Saved implements ForecastStore {
        final List<IssuedForecast> rows = new ArrayList<>();

        @Override
        public void save(List<IssuedForecast> forecasts) {
            rows.addAll(forecasts);
        }

        @Override
        public List<IssuedForecast> ofTrip(LocalDate serviceDate, String tripId) {
            return rows;
        }
    }

    static ForecastRecordingService service(Saved saved) {
        var settings = new KiedyProperties.Recording(true, Duration.ofMinutes(5), List.of(5, 15, 30, 60));
        return new ForecastRecordingService(null, ON_SCHEDULE, saved, null, settings);
    }

    @Test
    void keepsOnlyTheForecastsAboutAHorizonAwayAndNotOfPassedStops() {
        var saved = new Saved();
        int n = service(saved).record(List.of(new ForecastRecordingService.Active(DAY, trip("t1"))), NOW);
        // stop 1 is passed; stops 2 (5 min), 4 (30 min) and 5 (61 min: 60 +- 2.5) are at a horizon; stop 3 (12 min) is not
        assertThat(saved.rows).extracting(IssuedForecast::seq).containsExactly(2, 4, 5);
        assertThat(n).isEqualTo(3);
        var f = saved.rows.getFirst();
        assertThat(f.issuedAt()).isEqualTo(NOW);
        assertThat(f.serviceDate()).isEqualTo(DAY);
        assertThat(f.tripId()).isEqualTo("t1");
        assertThat(f.model()).isEqualTo("test");
        assertThat(f.p10()).isEqualTo(f.predicted().minusSeconds(60));
        assertThat(f.p90()).isEqualTo(f.predicted().plusSeconds(120));
    }

    @Test
    void aTripOnTwoVehiclesIsForecastOnce() {
        var saved = new Saved();
        service(saved).record(List.of(new ForecastRecordingService.Active(DAY, trip("t1")),
                new ForecastRecordingService.Active(DAY, trip("t1"))), NOW);
        assertThat(saved.rows).hasSize(3);
    }

    @Test
    void storesNothingWhenNothingIsAtAHorizon() {
        var saved = new Saved();
        var later = NOW.plus(Duration.ofMinutes(40));   // the last stop is 21 min ahead, the others passed
        assertThat(service(saved).record(List.of(new ForecastRecordingService.Active(DAY, trip("t1"))), later)).isEqualTo(0);
        assertThat(saved.rows).isEmpty();
    }
}
