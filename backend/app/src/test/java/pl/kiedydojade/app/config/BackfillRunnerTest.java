package pl.kiedydojade.app.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.domain.geo.Geo;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.bus.StoredPosition;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.core.bus.port.BackfillStore;
import pl.kiedydojade.core.bus.tracking.Backfill;

class BackfillRunnerTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 6);
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-12-11T12:00:00Z"), ZoneOffset.UTC);

    private static final class FakeStore implements BackfillStore {
        final List<List<Observation>> applied = new ArrayList<>();
        final List<Instant[]> ranges = new ArrayList<>();
        final List<StoredPosition> rows;

        FakeStore(List<StoredPosition> rows) {
            this.rows = rows;
        }

        @Override
        public List<StoredPosition> positions(Instant from, Instant to) {
            ranges.add(new Instant[] {from, to});
            return rows;
        }

        @Override
        public int apply(List<Observation> rematched, List<Observation> withPassages) {
            applied.add(rematched);
            return rematched.size();
        }
    }

    /** One trip of 2 stops along a 700 m line, 11:00-11:02 UTC on {@link #DAY}. */
    private static Timetable oneTrip() {
        double[][] pts = {{52.25, 20.950}, {52.25, 20.955}, {52.25, 20.960}};
        double[] along = new double[3];
        for (int i = 1; i < 3; i++) {
            along[i] = along[i - 1] + Geo.distanceM(pts[i - 1][0], pts[i - 1][1], pts[i][0], pts[i][1]);
        }
        var shape = new Polyline(List.of(pts), along);
        Instant t0 = Instant.parse("2026-12-06T11:00:00Z");
        var stops = List.of(
                new StopTime(0, "a", "A", pts[0][0], pts[0][1], t0, t0, 0, false),
                new StopTime(1, "b", "B", pts[2][0], pts[2][1], t0.plusSeconds(120), t0.plusSeconds(120), along[2], false));
        var trip = new Trip("T1", "134", DAY, "S", "1", "0", "East", "V", "S1", stops);
        return new Timetable(List.of(trip), java.util.Map.of("S1", shape));
    }

    private static BackfillRunner runner(FakeStore store, Timetable tt, LocalDate from, LocalDate to, boolean apply) {
        return new BackfillRunner(day -> tt, store, new Backfill(TrackerSettings.defaults()), from, to, apply, NOW);
    }

    private static Reading r(double lat, double lon, int sec) {
        return new Reading("V1", "134", "1", Instant.parse("2026-12-06T11:00:00Z").plusSeconds(sec), lat, lon);
    }

    @Test
    void reportOnlyNeverWrites() {
        var store = new FakeStore(List.of(new StoredPosition(r(52.25, 20.95, 0), null)));
        runner(store, new Timetable(List.of(), java.util.Map.of()), DAY, DAY, false).run(null);
        assertThat(store.applied).isEmpty();
        assertThat(store.ranges).isEmpty();   // a day without a timetable is skipped before anything is read
    }

    @Test
    void writesTheRematchedRowsOfAFinishedDayOnlyWhenAsked() {
        var rows = List.of(new StoredPosition(r(52.25, 20.950, 0), null), new StoredPosition(r(52.25, 20.955, 60), null),
                new StoredPosition(r(52.25, 20.960, 120), null));
        var dry = new FakeStore(rows);
        runner(dry, oneTrip(), DAY, DAY, false).run(null);
        assertThat(dry.applied).isEmpty();

        var wet = new FakeStore(rows);
        runner(wet, oneTrip(), DAY, DAY, true).run(null);
        assertThat(wet.applied).hasSize(1);
        assertThat(wet.applied.getFirst()).hasSize(3).allMatch(o -> o.ourTripId().equals("T1"));
        // the day is read as Warsaw's midnight to midnight
        assertThat(wet.ranges.getFirst()[0]).isEqualTo(Instant.parse("2026-12-05T23:00:00Z"));
        assertThat(wet.ranges.getFirst()[1]).isEqualTo(Instant.parse("2026-12-06T23:00:00Z"));
    }

    @Test
    void writingIsRefusedForTodayAndTheFuture() {
        var store = new FakeStore(List.of());
        var tt = new Timetable(List.of(), java.util.Map.of());
        assertThatThrownBy(() -> runner(store, tt, LocalDate.of(2026, 12, 11), LocalDate.of(2026, 12, 11), true).run(null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("finished days");
        assertThatThrownBy(() -> runner(store, tt, DAY, LocalDate.of(2026, 12, 12), true).run(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(store.applied).isEmpty();
    }

    @Test
    void aRangeEndingBeforeItsStartIsRejected() {
        var store = new FakeStore(List.of());
        assertThatThrownBy(() -> runner(store, new Timetable(List.of(), java.util.Map.of()), DAY, DAY.minusDays(1), false).run(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
