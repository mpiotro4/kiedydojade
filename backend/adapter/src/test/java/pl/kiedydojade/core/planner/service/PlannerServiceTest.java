package pl.kiedydojade.core.planner.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.adapter.cityapi.bus.RecordingPositionSource;
import pl.kiedydojade.adapter.gtfs.GtfsNetworkSource;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.core.bus.port.ObservationStore;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.forecast.forecaster.NaiveForecaster;
import pl.kiedydojade.core.planner.routing.Choice;
import pl.kiedydojade.domain.bus.AgreementStats;
import pl.kiedydojade.domain.bus.FilterSettings;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.support.TestData;

/** The planner on line 134's real timetable and six recorded minutes of its positions (6 December 2026, from 12:36). */
class PlannerServiceTest {
    private static final class NoStore implements ObservationStore {
        @Override
        public void save(List<Observation> observations) {}

        @Override
        public AgreementStats agreement(Instant since) {
            throw new UnsupportedOperationException();
        }
    }

    private static final Instant AFTER = Instant.parse("2026-12-06T11:42:00Z");

    private final Clock clock = Clock.fixed(AFTER, ZoneOffset.UTC);
    private final LiveTracking tracking = new LiveTracking(new GtfsTimetableSource(TestData.gtfs(), List.of("134")),
            new RecordingPositionSource(TestData.replay("134_1236-1242"), Set.of("134")), new NoStore(), clock, List.of(),
            FilterSettings.defaults(), TrackerSettings.defaults());
    private final PlannerService planner = new PlannerService(new GtfsNetworkSource(TestData.gtfs()), tracking,
            new NaiveForecaster(), (line, direction, stop, scheduled) -> List.of(3.0, -1.0, 2.0, 8.04), properties(), clock);

    private static KiedyProperties properties() {
        return new KiedyProperties(null, null, null, null, null, null, null, null, null, 1, false, null, null, null, null,
                null, null);
    }

    @BeforeEach
    void replay() {
        for (int i = 0; i < 24; i++) {
            tracking.pollOnce();
        }
        assertThat(planner.refreshTimetable()).isTrue();
    }

    private String id(String name) {
        return planner.places().places().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }

    @Test
    void theTimetableIsLoadedOncePerTimetableOfTheTracker() {
        assertThat(planner.ready()).isTrue();
        assertThat(planner.refreshTimetable()).isFalse();
    }

    @Test
    void aRideOnABusThatIsOnItsWayCarriesItsDelay() {
        // over every pair of stops of the line, so whichever buses the recording has on the road are met
        var names = tracking.activeTrips().stream().filter(p -> !p.passages().isEmpty())
                .map(p -> List.of(name(p.trip().stops().get(p.passages().getLast().index() + 2).name()),
                        name(p.trip().stops().getLast().name()))).toList();
        assertThat(names).isNotEmpty();
        var rides = names.stream().filter(n -> !n.get(0).equals(n.get(1)))
                .flatMap(n -> planner.plan(id(n.get(0)), id(n.get(1)), null, Choice.ANY).journeys().stream())
                .flatMap(j -> j.legs().stream()).filter(l -> "live".equals(l.source())).toList();

        assertThat(rides).isNotEmpty().allSatisfy(l -> {
            assertThat(l.line()).isEqualTo("134");
            assertThat(l.departureDelayMin()).isNotNull();
            assertThat(l.vehicle().lastStop()).isNotNull();                        // measured, not guessed
            assertThat(l.arrivalAt()).isGreaterThan(l.departureAt());
            assertThat(l.path().size()).isGreaterThan(l.stops().size());        // along the route, not straight
        });
    }

    private static String name(String withPole) {
        return pl.kiedydojade.domain.timetable.StopNames.base(withPole);
    }

    @Test
    void connectionsAreInOrderAndLeaveFromNowOn() {
        var plan = planner.plan(id("Metro Marymont"), id("Olesin"), null, Choice.ANY);

        assertThat(plan.live()).isTrue();
        assertThat(plan.forecast()).isTrue();
        assertThat(plan.journeys()).hasSizeGreaterThan(1).extracting(PlanJson.Journey::departureAt).isSorted()
                .allSatisfy(t -> assertThat(t).isGreaterThanOrEqualTo(AFTER.getEpochSecond()));
        assertThat(plan.journeys().getFirst().scheduled().durationMin()).isPositive();
    }

    @Test
    void anotherDayIsByTheTimetableAlone() {
        var plan = planner.plan(id("Metro Marymont"), id("Olesin"), Instant.parse("2026-12-07T09:00:00Z"), Choice.ANY);

        assertThat(plan.forecast()).isFalse();
        assertThat(plan.journeys()).isNotEmpty().allSatisfy(j -> {
            assertThat(j.forecast()).isFalse();
            assertThat(j.laterMin()).isZero();
            assertThat(j.arrivalP10()).isNull();
            assertThat(j.legs()).noneMatch(l -> "live".equals(l.source()) || "unseen".equals(l.source()));
        });
    }

    @Test
    void onlyDaysOfTheTimetableFromTodayOnAreCovered() {
        assertThat(planner.covers(AFTER)).isTrue();
        assertThat(planner.covers(Instant.parse("2026-12-07T09:00:00Z"))).isTrue();
        assertThat(planner.covers(Instant.parse("2026-12-05T09:00:00Z"))).isFalse();
        assertThat(planner.covers(Instant.parse("2026-12-20T09:00:00Z"))).isFalse();
    }

    @Test
    void usualIsTheMedianAndTheExtremes() {
        assertThat(planner.usual("134", "0", "x", AFTER)).isEqualTo(new PlanJson.Usual(4, 2.5, -1.0, 8.0));
    }
}
