package pl.kiedydojade.core.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.core.forecast.forecaster.NaiveForecaster;
import pl.kiedydojade.core.forecast.forecaster.TimetableForecaster;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.timetable.TripSchedule;

class ForecastEvaluationTest {
    static final Instant T0 = Instant.parse("2026-12-07T09:00:00Z");

    static Instant min(double m) {
        return T0.plusMillis(Math.round(m * 60_000));
    }

    /** Stops a, b, c at 10:00, 10:05, 10:15; the bus left them at 10:02, 10:08, 10:20. */
    static TripSchedule trip() {
        double[] sched = {0, 5, 15};
        double[] actual = {2, 8, 20};
        List<TripSchedule.Stop> stops = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            stops.add(new TripSchedule.Stop(i + 1, "s" + i, "S" + i, false, 52, 21, min(sched[i]), min(actual[i]),
                    "dwell", actual[i] - sched[i]));
        }
        return new TripSchedule("t1", "134", "X", "0", "1", stops);
    }

    static ForecastEvaluation.Row row(List<ForecastEvaluation.Row> rows, String model, String line) {
        return rows.stream().filter(r -> r.model().equals(model) && r.line().equals(line)).findFirst().orElseThrow();
    }

    @Test
    void judgesEachModelAgainstWhatHappened() {
        var eval = new ForecastEvaluation(List.of(new TimetableForecaster(), new NaiveForecaster()),
                List.of(5));
        eval.add(trip());
        var rows = eval.rows();
        assertThat(rows).hasSize(4);
        assertThat(rows.getFirst().line()).isEqualTo(ForecastEvaluation.ALL_LINES);

        // b asked at 10:03 (a passed 2 min late), c asked at 10:15 (b passed 3 min late)
        var tt = row(rows, "timetable", "*");
        assertThat(tt.n()).isEqualTo(2);                         // the first stop is not judged
        assertThat(tt.maeMin()).isCloseTo(4, within(1e-9));      // 3 and 5 min too early
        assertThat(tt.biasMin()).isCloseTo(-4, within(1e-9));
        assertThat(tt.tooEarly()).isCloseTo(1, within(1e-9));
        assertThat(Double.isNaN(tt.coverage())).isTrue();

        var naive = row(rows, "naive-keep-delay-v1", "134");
        assertThat(naive.maeMin()).isCloseTo(1.5, within(1e-9));   // 1 and 2 min too early
        assertThat(naive.within2()).isCloseTo(1, within(1e-9));
    }

    @Test
    void aModelSeesOnlyWhatWasKnownThenAndItsRangeIsChecked() {
        List<TripSchedule> seen = new ArrayList<>();
        Forecaster ranged = new Forecaster() {
            @Override
            public String version() {
                return "ranged";
            }

            @Override
            public Optional<Forecast> forecast(TripSchedule trip, int stopSeq, Instant asOf) {
                seen.add(trip);
                // b: 10:06-10:10 holds 10:08; c: 10:16-10:18 misses 10:20
                return Optional.of(stopSeq == 2 ? new Forecast(min(8), min(6), min(10), "ranged")
                        : new Forecast(min(17), min(16), min(18), "ranged"));
            }
        };
        var eval = new ForecastEvaluation(List.of(ranged), List.of(5));
        eval.add(trip());
        assertThat(seen.getFirst().stops().get(1).actual()).isNull();     // b asked at 10:03: not passed yet
        assertThat(seen.getFirst().stops().get(0).actual()).isEqualTo(min(2));
        assertThat(seen.get(1).stops().get(2).actual()).isNull();
        var r = row(eval.rows(), "ranged", "*");
        assertThat(r.coverage()).isCloseTo(0.5, within(1e-9));
        assertThat(r.meanWidthMin()).isCloseTo(3, within(1e-9));
        assertThat(r.tooEarly()).isCloseTo(0.5, within(1e-9));
        // actual - forecast: 0 min at b, 3 min at c
        assertThat(r.lowMin()).isCloseTo(0.3, within(1e-9));
        assertThat(r.highMin()).isCloseTo(2.7, within(1e-9));
    }
}
