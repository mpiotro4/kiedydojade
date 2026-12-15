package pl.kiedydojade.core.forecast;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.domain.timetable.TripSchedule;

class NaiveForecasterTest {
    static final Instant T = Instant.parse("2026-12-06T09:00:00Z");
    final NaiveForecaster f = new NaiveForecaster();

    static TripSchedule.Stop stop(int seq, int schedMin, Integer actualMin) {
        Instant sched = T.plusSeconds(schedMin * 60L);
        return new TripSchedule.Stop(seq, "s" + seq, "S" + seq, false, 52.3, 21.0, sched,
                actualMin == null ? null : T.plusSeconds(actualMin * 60L), actualMin == null ? null : "dwell",
                actualMin == null ? null : (double) (actualMin - schedMin));
    }

    static TripSchedule trip(TripSchedule.Stop... stops) {
        return new TripSchedule("t1", "134", "Olesin", "0", "004", List.of(stops));
    }

    @Test
    void theBusKeepsItsLastMeasuredDelay() {
        var trip = trip(stop(1, 0, 2), stop(2, 5, 8), stop(3, 10, null), stop(4, 20, null));
        var at = f.forecast(trip, 4, T.plusSeconds(9 * 60)).orElseThrow();
        assertThat(at.at()).isEqualTo(T.plusSeconds(23 * 60));     // 20 + 3 min late at stop 2
        assertThat(at.p10()).isNull();
        assertThat(at.model()).isEqualTo("naive-keep-delay-v1");
    }

    @Test
    void anEarlyBusWaitsForItsTime() {
        var trip = trip(stop(1, 5, 3), stop(2, 10, null));
        assertThat(f.forecast(trip, 2, T.plusSeconds(4 * 60)).orElseThrow().at()).isEqualTo(T.plusSeconds(600));
    }

    @Test
    void nothingWithoutAMeasurementOrForAStopAlreadyPassed() {
        var notStarted = trip(stop(1, 0, null), stop(2, 5, null));
        assertThat(f.forecast(notStarted, 2, T)).isEmpty();
        var passed = trip(stop(1, 0, 1), stop(2, 5, 6));
        assertThat(f.forecast(passed, 2, T.plusSeconds(7 * 60))).isEmpty();
    }

    @Test
    void anOldMeasurementIsNotCarriedForward() {
        var trip = trip(stop(1, 0, 1), stop(2, 60, null));
        assertThat(f.forecast(trip, 2, T.plusSeconds(30 * 60))).isEmpty();
    }

    @Test
    void neverBeforeTheMomentAsked() {
        var trip = trip(stop(1, 0, 4), stop(2, 5, null));
        // 4 min late: expected at 9:09, but at 9:10 it has not come yet
        assertThat(f.forecast(trip, 2, T.plusSeconds(10 * 60)).orElseThrow().at()).isEqualTo(T.plusSeconds(600));
    }
}
