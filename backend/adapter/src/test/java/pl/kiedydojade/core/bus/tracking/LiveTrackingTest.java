package pl.kiedydojade.core.bus.tracking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.adapter.cityapi.bus.RecordingPositionSource;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.domain.bus.AgreementStats;
import pl.kiedydojade.domain.bus.FilterSettings;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.bus.Poll;
import pl.kiedydojade.domain.bus.SignalGap;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.core.bus.port.ObservationStore;
import pl.kiedydojade.support.TestData;

class LiveTrackingTest {
    private static final class MemoryStore implements ObservationStore {
        final List<Observation> saved = new ArrayList<>();

        @Override
        public void save(List<Observation> observations) {
            saved.addAll(observations);
        }

        @Override
        public AgreementStats agreement(Instant since) {
            throw new UnsupportedOperationException();
        }
    }

    /** A clock the test moves by hand. */
    private static final class TestClock extends Clock {
        final AtomicReference<Instant> now = new AtomicReference<>();

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    private final TestClock clock = new TestClock();
    private final MemoryStore store = new MemoryStore();

    private LiveTracking tracking(List<LiveTracking.Window> hours) {
        clock.now.set(Instant.parse("2026-12-06T11:36:00Z"));
        return new LiveTracking(new GtfsTimetableSource(TestData.gtfs(), List.of("134")),
                new RecordingPositionSource(TestData.replay("134_1236-1242"), java.util.Set.of("134")), store, clock, hours,
                FilterSettings.defaults(), TrackerSettings.defaults());
    }

    @Test
    void pollingARecordingStoresObservationsAndFillsTheLiveState() {
        var t = tracking(List.of());
        for (int i = 0; i < 24; i++) {
            t.pollOnce();
        }
        assertThat(store.saved).hasSize(45);   // as in the Python replay: 43 matched + 2 GPS jumps
        assertThat(store.saved).allMatch(o -> o.matcherVersion() == Processor.MATCHER_VERSION);
        var state = t.state();
        assertThat(state.views()).containsOnlyKeys("1918", "1710", "4418", "8442");
        assertThat(state.lastError()).isNull();
        assertThat(state.lastPoll()).isNotNull();
        assertThat(t.progress("1710")).isPresent();
        assertThat(t.progress("nobody")).isEmpty();
    }

    @Test
    void passagesFoundInReadingsAreHandedOverWithTheObservationsAndAddUpToTheTrackersTrip() {
        var t = tracking(List.of());
        for (int i = 0; i < 24; i++) {
            t.pollOnce();
        }
        var all = store.saved.stream().flatMap(o -> o.passages().stream()).toList();
        assertThat(all).isNotEmpty();
        assertThat(store.saved).filteredOn(o -> !o.passages().isEmpty())
                .allMatch(o -> o.status() != null && o.status().trip() != null);
        for (String vehicle : List.of("1918", "1710", "4418", "8442")) {
            var progress = t.progress(vehicle);
            if (progress.isEmpty()) {
                continue;
            }
            var stored = store.saved.stream()
                    .filter(o -> o.reading().vehicle().equals(vehicle) && o.status() != null
                            && progress.get().trip().equals(o.status().trip()))
                    .flatMap(o -> o.passages().stream()).toList();
            assertThat(stored).as("vehicle %s", vehicle).isEqualTo(progress.get().passages());
        }
    }

    @Test
    void reloadingTheTimetableReadsTheSourceAgainAndKeepsTheLiveState() {
        var loads = new java.util.concurrent.atomic.AtomicInteger();
        var source = new GtfsTimetableSource(TestData.gtfs(), List.of("134"));
        clock.now.set(Instant.parse("2026-12-06T11:36:00Z"));
        var t = new LiveTracking(day -> {
            loads.incrementAndGet();
            return source.forDay(day);
        }, new RecordingPositionSource(TestData.replay("134_1236-1242"), java.util.Set.of("134")), store, clock,
                List.of(), FilterSettings.defaults(), TrackerSettings.defaults());
        t.pollOnce();
        t.pollOnce();
        assertThat(loads).hasValue(1);   // one load for the day

        t.reloadTimetable();

        assertThat(loads).hasValue(2);
        assertThat(t.state().views()).isNotEmpty();   // vehicles are still tracked
        t.pollOnce();                                  // and polling goes on
        assertThat(loads).hasValue(2);
    }

    @Test
    void nothingIsPolledOutsideCollectionHours() {
        var t = tracking(List.of(new LiveTracking.Window(LocalTime.of(6, 0), LocalTime.of(10, 0))));   // it is 12:36 local
        t.pollOnce();
        assertThat(store.saved).isEmpty();
        assertThat(t.state().timetable()).isNotNull();   // the timetable is loaded anyway
    }

    @Test
    void aFailedPollIsRememberedAndTheNextOneClearsIt() {
        var t = tracking(List.of());
        for (int i = 0; i < 24; i++) {
            t.pollOnce();
        }
        assertThatThrownBy(t::pollOnce).isInstanceOf(java.util.NoSuchElementException.class);   // recording is over
        t.recordError("boom");
        assertThat(t.state().lastError()).endsWith("boom");
    }

    @Test
    void trackersSurviveAServiceDayChange() {
        var t = tracking(List.of());
        t.pollOnce();
        var before = t.state().views().keySet();
        assertThat(before).isNotEmpty();
        clock.now.set(Instant.parse("2026-12-06T23:30:00Z"));   // 00:30 local on the next service day: new timetable
        t.pollOnce();
        assertThat(t.state().views().keySet()).containsAll(before);
        assertThat(t.state().timetable().trips()).isNotNull();
    }

    @Test
    void dataStopsBeingReceivedWhenNoNewReadingCameForTooLong() {
        var t = tracking(List.of());
        var max = java.time.Duration.ofMinutes(10);
        var start = clock.instant();
        clock.now.set(start.plusSeconds(600));
        assertThat(t.receivingData(max)).isTrue();    // just started: nothing is expected yet
        clock.now.set(start.plusSeconds(601));
        assertThat(t.receivingData(max)).isFalse();

        clock.now.set(start);
        for (int i = 0; i < 24; i++) {
            t.pollOnce();
        }
        clock.now.set(start.plusSeconds(600));
        t.recordError("API down");
        assertThat(t.receivingData(max)).isTrue();
        clock.now.set(start.plusSeconds(601));
        assertThat(t.receivingData(max)).isFalse();   // failed polls do not count
    }

    @Test
    void noDataIsExpectedOutsideCollectionHoursOrRightAfterTheyStart() {
        var t = tracking(List.of(new LiveTracking.Window(LocalTime.of(14, 0), LocalTime.of(16, 0))));   // it is 12:36
        var max = java.time.Duration.ofMinutes(10);
        clock.now.set(Instant.parse("2026-12-06T12:00:00Z"));   // 13:00 local
        assertThat(t.receivingData(max)).isTrue();
        clock.now.set(Instant.parse("2026-12-06T13:05:00Z"));   // 14:05
        assertThat(t.receivingData(max)).isTrue();
        clock.now.set(Instant.parse("2026-12-06T13:11:00Z"));   // 14:11
        assertThat(t.receivingData(max)).isFalse();
    }

    /** One bus on the straight route, polled at the given seconds; NaN along: the poll does not have it. */
    private LiveTracking oneBus(double[]... polls) {
        var route = Fixtures.straightRoute();
        clock.now.set(Fixtures.T0);
        var left = new java.util.ArrayDeque<>(List.of(polls));
        var t = new LiveTracking(day -> route.tt(), () -> {
            double[] p = left.pop();
            return new Poll(Double.isNaN(p[0]) ? List.of() : List.of(Fixtures.readingAt(route.shape(), p[0], p[1])),
                    java.util.Map.of(), Fixtures.at(p[1]));
        }, store, clock, List.of(), FilterSettings.defaults(), TrackerSettings.defaults());
        for (int i = 0; i < polls.length; i++) {
            t.pollOnce();
        }
        return t;
    }

    @Test
    void aBusSilentOnItsWayIsReportedLostSinceItsLastReading() {
        double[] start = {0, 0}, way = {700, 75};
        assertThat(oneBus(start, way, new double[] {Double.NaN, 200}).state().lostSince()).isEmpty();   // 125 s: normal
        var t = oneBus(start, way, new double[] {Double.NaN, 300});
        assertThat(t.state().lostSince()).containsOnlyKeys("V1").containsValue(Fixtures.at(75));
        assertThat(t.progress("V1").orElseThrow().lostSince()).isEqualTo(Fixtures.at(75));
    }

    @Test
    void aBusSilentAtATerminusIsNotLost() {
        double[] silent = {Double.NaN, 900};
        assertThat(oneBus(new double[] {0, 0}, silent).state().lostSince()).isEmpty();
        assertThat(oneBus(new double[] {0, 0}, new double[] {700, 75}, new double[] {1900, 235}, silent).state().lostSince())
                .isEmpty();
    }

    @Test
    void aBusHeardAgainIsNotLostAndTheGapIsKept() {
        var t = oneBus(new double[] {0, 0}, new double[] {700, 75}, new double[] {Double.NaN, 600}, new double[] {1100, 900});
        assertThat(t.state().lostSince()).isEmpty();
        assertThat(t.progress("V1").orElseThrow().gaps())
                .containsExactly(new SignalGap(Fixtures.at(75), Fixtures.at(900)));
    }
}
