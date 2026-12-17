package pl.kiedydojade.app.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.core.forecast.forecaster.NaiveForecaster;
import pl.kiedydojade.core.forecast.forecaster.SegmentForecaster;
import pl.kiedydojade.core.forecast.forecaster.TimetableForecaster;
import pl.kiedydojade.core.forecast.port.MeasuredTrips;
import pl.kiedydojade.core.forecast.port.SegmentHistory;
import pl.kiedydojade.domain.forecast.ForecastSettings;
import pl.kiedydojade.domain.forecast.SegmentStats;
import pl.kiedydojade.domain.forecast.SegmentTraversal;
import pl.kiedydojade.domain.timetable.TripSchedule;

class EvaluationRunnerTest {
    static final LocalDate DAY = LocalDate.of(2026, 12, 7);
    static final Instant T0 = Instant.parse("2026-12-07T09:00:00Z");

    static TripSchedule trip(String id, String line) {
        List<TripSchedule.Stop> stops = new ArrayList<>();
        int[] sched = {0, 5, 15};
        int[] actual = {2, 8, 20};
        for (int i = 0; i < 3; i++) {
            stops.add(new TripSchedule.Stop(i + 1, "s" + i, "S" + i, false, 52, 21, T0.plusSeconds(60L * sched[i]),
                    T0.plusSeconds(60L * actual[i]), "dwell", (double) (actual[i] - sched[i])));   // the naive model needs the delay
        }
        return new TripSchedule(id, line, "X", "0", "1", stops);
    }

    static final SegmentHistory EMPTY = new SegmentHistory() {
        @Override
        public List<SegmentStats> typicalTimes(LocalDate from, LocalDate to) {
            return List.of();
        }

        @Override
        public List<SegmentTraversal> crossings(Instant from, Instant to) {
            return List.of();
        }

        @Override
        public Optional<String> dayType(LocalDate day) {
            return Optional.empty();
        }
    };

    /** The runner as the configuration wires it: the three models, the segment one reading the switching history. */
    static EvaluationRunner runner(MeasuredTrips trips, LocalDate from, LocalDate to, List<String> lines) {
        var preloaded = new SwitchingHistory();
        return new EvaluationRunner(trips, EMPTY, preloaded,
                List.of(new TimetableForecaster(), new NaiveForecaster(),
                        new SegmentForecaster(preloaded, ForecastSettings.DEFAULTS)),
                ForecastSettings.DEFAULTS, from, to, lines);
    }

    @Test
    void judgesTheThreeModelsOnTheChosenLines() {
        List<LocalDate> asked = new ArrayList<>();
        var runner = runner(day -> {
            asked.add(day);
            return List.of(trip("t1", "134"), trip("t2", "326"));
        }, DAY, DAY.plusDays(1), List.of("134"));
        runner.run(null);
        assertThat(asked).containsExactly(DAY, DAY.plusDays(1));
        var rows = runner.rows();
        assertThat(rows).extracting(r -> r.model()).contains("timetable", "naive-keep-delay-v1", "segments-v1");
        assertThat(rows).extracting(r -> r.line()).containsOnly("*", "134");
        assertThat(EvaluationRunner.table(rows)).contains("keep-delay").contains("p10-p90");
    }

    @Test
    void refusesABackwardsPeriod() {
        var runner = runner(day -> List.of(), DAY, DAY.minusDays(1), List.of());
        assertThatThrownBy(() -> runner.run(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
