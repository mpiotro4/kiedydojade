package pl.kiedydojade.core.forecast.forecaster;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.core.forecast.SegmentBaseline;
import pl.kiedydojade.core.forecast.port.SegmentHistory;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.forecast.ForecastSettings;
import pl.kiedydojade.domain.forecast.SegmentStats;
import pl.kiedydojade.domain.forecast.SegmentTraversal;
import pl.kiedydojade.domain.timetable.TripSchedule;

class SegmentForecasterTest {
    /** Monday 2026-12-07, 10:00 in Warsaw. */
    static final Instant T0 = Instant.parse("2026-12-07T09:00:00Z");
    static final LocalDate DAY = LocalDate.of(2026, 12, 7);
    static final ForecastSettings SETTINGS = ForecastSettings.DEFAULTS;

    /** Stops a, b, c scheduled at 10:00, 10:05, 10:15; {@code actuals} in minutes after 10:00, null = not passed. */
    static TripSchedule trip(Double... actuals) {
        String[] ids = {"a", "b", "c"};
        int[] sched = {0, 5, 15};
        List<TripSchedule.Stop> stops = new ArrayList<>();
        for (int i = 0; i < ids.length; i++) {
            Instant actual = i < actuals.length && actuals[i] != null ? min(actuals[i]) : null;
            stops.add(new TripSchedule.Stop(i + 1, ids[i], ids[i].toUpperCase(), false, 52, 21, min(sched[i]), actual,
                    actual == null ? null : "dwell", null));
        }
        return new TripSchedule("t1", "134", "X", "0", "1", stops);
    }

    static Instant min(double m) {
        return T0.plusMillis(Math.round(m * 60_000));
    }

    static SegmentStats overall(String from, String to, double median, double p10, double p90) {
        return new SegmentStats(from, to, null, null, median, p10, p90, 50);
    }

    static class FakeHistory implements SegmentHistory {
        final List<SegmentStats> stats = new ArrayList<>();
        final List<SegmentTraversal> crossings = new ArrayList<>();
        LocalDate askedFrom;
        LocalDate askedTo;
        Instant crossingsTo;
        int loads;

        @Override
        public List<SegmentStats> typicalTimes(LocalDate from, LocalDate to) {
            loads++;
            askedFrom = from;
            askedTo = to;
            return stats;
        }

        @Override
        public List<SegmentTraversal> crossings(Instant from, Instant to) {
            crossingsTo = to;
            return crossings.stream().filter(c -> c.endedAt().isAfter(from) && !c.endedAt().isAfter(to)).toList();
        }

        @Override
        public Optional<String> dayType(LocalDate day) {
            return Optional.of("PcS");
        }
    }

    static double minutesOf(Forecast f) {
        return (f.at().toEpochMilli() - T0.toEpochMilli()) / 60_000.0;
    }

    @Test
    void aPreparedDayIsNotLoadedAgainByTheFirstForecast() {
        var h = new FakeHistory();
        var f = new SegmentForecaster(h, SETTINGS);
        f.prepare(T0);
        f.prepare(T0);
        f.forecast(trip(2.0), 2, min(3));
        assertThat(h.loads).isEqualTo(1);
    }

    @Test
    void withoutHistoryTheTimetableCarriesTheDelayOn() {
        var h = new FakeHistory();
        var f = new SegmentForecaster(h, SETTINGS);
        Map<Integer, Forecast> out = f.forecastTrip(trip(2.0), min(3));   // left a 2 min late
        assertThat(out).containsOnlyKeys(2, 3);
        assertThat(minutesOf(out.get(2))).isCloseTo(7, within(1e-6));    // 5 min on the timetable
        assertThat(minutesOf(out.get(3))).isCloseTo(17, within(1e-6));
        assertThat(out.get(2).p90()).isAfter(out.get(2).at());
        assertThat(out.get(2).model()).isEqualTo(SegmentForecaster.VERSION);
    }

    @Test
    void addsTypicalCrossingTimesFromTheLastPassedStop() {
        var h = new FakeHistory();
        h.stats.add(overall("a", "b", 480, 420, 600));   // 8 min, the timetable says 5
        h.stats.add(overall("b", "c", 720, 600, 900));   // 12 min, the timetable says 10
        var out = new SegmentForecaster(h, SETTINGS).forecastTrip(trip(0.0), min(1));
        assertThat(minutesOf(out.get(2))).isCloseTo(8, within(1e-6));
        assertThat(minutesOf(out.get(3))).isCloseTo(20, within(1e-6));
        // the range of c adds up both segments' spreads
        double below = (out.get(3).at().toEpochMilli() - out.get(3).p10().toEpochMilli()) / 1000.0;
        assertThat(below).isCloseTo(Math.hypot(60, 120), within(0.01));
    }

    @Test
    void theRangeIsAtLeastAsWideAsTheBacktestMeasured() {
        var h = new FakeHistory();
        h.stats.add(overall("a", "b", 480, 470, 490));   // a narrow spread of its own: 10 s
        h.stats.add(overall("b", "c", 720, 710, 730));
        var settings = new ForecastSettings(28, 5, 30, 10, 15, true,
                List.of(new pl.kiedydojade.domain.forecast.ErrorBand(5, -3, 4)));
        var out = new SegmentForecaster(h, settings).forecastTrip(trip(0.0), min(1));
        double below = (out.get(3).at().toEpochMilli() - out.get(3).p10().toEpochMilli()) / 1000.0;
        double above = (out.get(3).p90().toEpochMilli() - out.get(3).at().toEpochMilli()) / 1000.0;
        assertThat(below).isCloseTo(180, within(0.01));
        assertThat(above).isCloseTo(240, within(0.01));
        assertThat(minutesOf(out.get(3))).isCloseTo(20, within(1e-6));   // the forecast itself does not move
    }

    @Test
    void theMeasuredErrorIsInterpolatedBetweenLeadTimes() {
        var s = new ForecastSettings(28, 5, 30, 10, 15, true, List.of(
                new pl.kiedydojade.domain.forecast.ErrorBand(30, -6, 8),
                new pl.kiedydojade.domain.forecast.ErrorBand(10, -2, 4)));   // given out of order
        assertThat(s.bandAt(5).lowMin()).isEqualTo(-2);
        assertThat(s.bandAt(20).lowMin()).isCloseTo(-4, within(1e-9));
        assertThat(s.bandAt(20).highMin()).isCloseTo(6, within(1e-9));
        assertThat(s.bandAt(90).highMin()).isEqualTo(8);
        assertThat(ForecastSettings.DEFAULTS.bandAt(10)).isNull();
    }

    @Test
    void historyComesOnlyFromTheDaysBefore() {
        var h = new FakeHistory();
        new SegmentForecaster(h, SETTINGS).forecastTrip(trip(0.0), min(1));
        assertThat(h.askedTo).isEqualTo(DAY);
        assertThat(h.askedFrom).isEqualTo(DAY.minusDays(SETTINGS.historyDays()));
        assertThat(h.crossingsTo).isEqualTo(min(1));
    }

    @Test
    void anEarlyBusWaitsForItsDeparture() {
        var h = new FakeHistory();
        h.stats.add(overall("a", "b", 120, 100, 150));   // 2 min: it would be at b at 10:02, leaves 10:05
        h.stats.add(overall("b", "c", 600, 540, 660));
        var out = new SegmentForecaster(h, SETTINGS).forecastTrip(trip(0.0), min(0.5));
        assertThat(minutesOf(out.get(2))).isCloseTo(5, within(1e-6));
        assertThat(minutesOf(out.get(3))).isCloseTo(15, within(1e-6));

        var noHold = new ForecastSettings(28, 5, 30, 10, 15, false);
        var free = new SegmentForecaster(h, noHold).forecastTrip(trip(0.0), min(0.5));
        assertThat(minutesOf(free.get(2))).isCloseTo(2, within(1e-6));
    }

    @Test
    void aStopNotPassedYetIsNotForecastInThePast() {
        var h = new FakeHistory();
        h.stats.add(overall("a", "b", 240, 200, 300));
        var out = new SegmentForecaster(h, SETTINGS).forecastTrip(trip(0.0), min(30));   // stuck: no b by 10:30
        assertThat(minutesOf(out.get(2))).isCloseTo(30, within(1e-6));
        assertThat(out.get(2).p10()).isEqualTo(min(30));
    }

    @Test
    void liveCrossingsOfOtherLinesSlowTheSegmentsJustAhead() {
        var h = new FakeHistory();
        h.stats.add(overall("a", "b", 300, 240, 360));
        h.stats.add(overall("b", "c", 600, 540, 700));
        // a 326 crossed b -> c in 15 min instead of 10, ending a minute ago
        h.crossings.add(new SegmentTraversal("b", "c", "326", min(-16), min(-1)));
        var out = new SegmentForecaster(h, SETTINGS).forecastTrip(trip(0.0), min(0));
        double ahead = 5;   // the bus reaches b -> c in 5 min
        double expected = 5 + 10 + 5 * Math.exp(-ahead / SETTINGS.horizonTauMin());
        assertThat(minutesOf(out.get(3))).isCloseTo(expected, within(1e-3));
        assertThat(minutesOf(out.get(2))).isCloseTo(5, within(1e-6));   // no live data on a -> b
    }

    @Test
    void fallsBackToACoarserLevelWhenAHalfHourHasTooFewCrossings() {
        var h = new FakeHistory();
        int slot = SegmentBaseline.slot(min(0));
        h.stats.add(new SegmentStats("a", "b", "weekday", slot, 60, 50, 70, 2));    // too few
        h.stats.add(new SegmentStats("a", "b", null, slot, 360, 300, 420, 20));     // half hour, any day
        h.stats.add(overall("a", "b", 900, 800, 1000));
        var out = new SegmentForecaster(h, new ForecastSettings(28, 5, 30, 10, 15, false))
                .forecastTrip(trip(0.0), min(0));
        assertThat(minutesOf(out.get(2))).isCloseTo(6, within(1e-6));
    }

    @Test
    void aTripNotStartedLeavesOnTimeAndAFinishedOneHasNoForecast() {
        var h = new FakeHistory();
        var f = new SegmentForecaster(h, SETTINGS);
        var notStarted = f.forecastTrip(trip(), min(-10));
        assertThat(minutesOf(notStarted.get(1))).isCloseTo(0, within(1e-6));
        assertThat(minutesOf(notStarted.get(3))).isCloseTo(15, within(1e-6));
        assertThat(f.forecastTrip(trip(0.0, 6.0, 16.0), min(17))).isEmpty();
        assertThat(f.forecast(trip(0.0, 6.0), 3, min(7))).isPresent();
        assertThat(f.forecast(trip(0.0, 6.0), 2, min(7))).isEmpty();   // b already passed
    }

    @Test
    void aFailingDatabaseGivesNoForecastInsteadOfAnError() {
        var h = new FakeHistory() {
            @Override
            public List<SegmentStats> typicalTimes(LocalDate from, LocalDate to) {
                throw new IllegalStateException("db down");
            }
        };
        assertThat(new SegmentForecaster(h, SETTINGS).forecast(trip(0.0), 2, min(1))).isEmpty();
    }
}
