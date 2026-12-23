package pl.kiedydojade.core.bus.tracking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static pl.kiedydojade.core.bus.tracking.Fixtures.T0;
import static pl.kiedydojade.core.bus.tracking.Fixtures.at;
import static pl.kiedydojade.core.bus.tracking.Fixtures.readingAt;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.domain.geo.Geo;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.enums.MatchStatus;
import pl.kiedydojade.domain.bus.Passage;
import pl.kiedydojade.domain.enums.PassageMethod;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.bus.Status;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.support.TestData;
import pl.kiedydojade.domain.enums.Language;

/** Stop passage detection, trip matching and delay, on a synthetic route and the real line 134 timetable. */
class VehicleTrackerTest {
    private static final TrackerSettings CFG = TrackerSettings.defaults();

    private static Status[] run(VehicleTracker tr, Fixtures.Route route, double[][] path) {
        Status last = null;
        for (double[] p : path) {
            last = tr.update(readingAt(route.shape(), p[0], p[1]), route.tt());
        }
        return new Status[] {last};
    }

    // ------------------------------------------------------------ synthetic straight route

    @Test
    void movingBackOnTheOnlyTripDoesNotCloseItForGood() {
        var route = Fixtures.straightRoute();
        var tr = new VehicleTracker(CFG);
        Status st = null;
        // drives on to 1000 m, slips back to 600 m (jitter, a turn-around), then continues
        for (double[] p : new double[][] {{100, 600}, {500, 1500}, {1000, 1800}, {600, 1830}, {700, 1900}, {1200, 2000}}) {
            st = tr.update(readingAt(route.shape(), p[0], p[1]), route.tt());
            assertThat(st.status()).isNotEqualTo(MatchStatus.UNMATCHED);
            assertThat(st.trip().tripId()).isEqualTo("T1");
        }
    }

    @Test
    void aBusAlreadyOnItsTripStaysMatchedWhenItIsMoreThan40MinutesLate() {
        var route = Fixtures.straightRoute();
        var tr = new VehicleTracker(CFG);
        Status st = null;
        double[][] path = {{100, 600}, {500, 1500}, {1000, 2600}, {1500, 2800}, {1800, 3000}};   // {metres along, seconds}
        for (double[] p : path) {   // the last two readings are after scheduled end + 40 min (2640 s)
            st = tr.update(readingAt(route.shape(), p[0], p[1]), route.tt());
            assertThat(st.status()).isNotEqualTo(MatchStatus.UNMATCHED);
            assertThat(st.trip().tripId()).isEqualTo("T1");
        }
        assertThat(st.delayMin()).isGreaterThan(40);
    }

    @Test
    void withTheOldFixedWindowTheSameBusWouldBeDropped() {
        var route = Fixtures.straightRoute();
        var old = new TrackerSettings(150, 20, 40, 40, 50, 200, 20, 15, 60, 180, 40, 10, 3, 80, 180);   // sticky = post: no extension
        var tr = new VehicleTracker(old);
        Status st = null;
        for (double[] p : new double[][] {{100, 600}, {500, 1500}, {1000, 2600}, {1500, 2800}}) {
            st = tr.update(readingAt(route.shape(), p[0], p[1]), route.tt());
        }
        assertThat(st.status()).isEqualTo(MatchStatus.UNMATCHED);
    }

    @Test
    void aBusThatAppearsAfterTheWindowIsStillNotMatched() {
        // the extension is for the trip it is already on; a new match still needs the normal window
        var route = Fixtures.straightRoute();
        var tr = new VehicleTracker(CFG);
        Status st = tr.update(readingAt(route.shape(), 1100, 2700), route.tt());
        assertThat(st.status()).isEqualTo(MatchStatus.UNMATCHED);
    }

    @Test
    void departureAfterDwellIsLastReadingAtStop() {
        var route = Fixtures.straightRoute();
        var tr = new VehicleTracker(CFG);
        // waits at the terminus (stop 0) for 3 readings, leaves, stands at stop 1 for 45 s
        Status st = run(tr, route, new double[][] {{0, -30}, {5, -15}, {2, 0}, {200, 15}, {480, 45}, {500, 60},
                {505, 75}, {520, 90}, {700, 105}})[0];
        Passage p0 = tr.passages().get(0);
        Passage p1 = tr.passages().get(1);
        assertThat(p0.index()).isZero();
        assertThat(p0.method()).isEqualTo(PassageMethod.DWELL);
        assertThat(p0.actual()).isEqualTo(T0);                                    // left at 0 s
        assertThat(p1.index()).isEqualTo(1);
        assertThat(p1.method()).isEqualTo(PassageMethod.DWELL);
        assertThat(p1.actual()).isEqualTo(at(90));                                // last reading at stop 1
        assertThat(st.status()).isEqualTo(MatchStatus.CONFIRMED);
        assertThat(st.delayMin()).isCloseTo(0.5, within(1e-9));                   // scheduled 11:01:00, left 11:01:30
    }

    @Test
    void skippedRequestStopIsInterpolated() {
        var route = Fixtures.straightRoute();
        var tr = new VehicleTracker(CFG);
        // 15 s gap jumps from 300 m to 700 m: stop 1 (500 m) never seen within 50 m
        run(tr, route, new double[][] {{0, -20}, {0, 0}, {300, 30}, {700, 45}, {800, 60}});
        Passage p1 = tr.passages().stream().filter(p -> p.index() == 1).findFirst().orElseThrow();
        assertThat(p1.method()).isEqualTo(PassageMethod.INTERPOLATED);
        assertThat(p1.actual()).isEqualTo(at(37.5));                              // halfway between 30 s and 45 s
        assertThat(p1.delayMin()).isCloseTo(37.5 / 60 - 1, within(1e-9));         // 22.5 s early
    }

    @Test
    void severalStopsInOneGapAreAllRecordedInOrder() {
        var route = Fixtures.straightRoute();
        var tr = new VehicleTracker(CFG);
        run(tr, route, new double[][] {{0, -20}, {0, 0}, {100, 10}, {1700, 130}});
        assertThat(tr.passages()).extracting(Passage::index).containsExactly(0, 1, 2, 3);
        for (int i = 0; i + 1 < tr.passages().size(); i++) {
            assertThat(tr.passages().get(i).actual()).isBefore(tr.passages().get(i + 1).actual());
        }
    }

    @Test
    void terminusArrivalFinishesTrip() {
        var route = Fixtures.straightRoute();
        var tr = new VehicleTracker(CFG);
        Status st = run(tr, route, new double[][] {{0, -20}, {0, 0}, {1000, 120}, {1980, 240}})[0];
        Passage last = tr.passages().getLast();
        assertThat(last.index()).isEqualTo(4);
        assertThat(last.method()).isEqualTo(PassageMethod.ARRIVAL);
        assertThat(st.trip()).isEqualTo(route.trip());
        assertThat(st.delayNote().text(Language.PL)).isEqualTo("dojechał do pętli końcowej");   // stays until a next trip exists
    }

    @Test
    void aBusWaitingAtItsFirstStopThroughABreakTakesTheTripItActuallyRuns() {
        // the brigade has trips from the same terminus at 11:00 and 12:15; the bus waits there from 10:55
        // and leaves at 12:15. It ran the 12:15 trip on time, not the 11:00 one 75 minutes late.
        var route = Fixtures.straightRoute();
        Trip first = route.trip();
        List<StopTime> later = first.stops().stream()
                .map(s -> new StopTime(s.seq(), s.stopId(), s.name(), s.lat(), s.lon(), s.arr().plus(Duration.ofMinutes(75)),
                        s.dep().plus(Duration.ofMinutes(75)), s.alongM(), s.requestStop()))
                .toList();
        Trip second = new Trip("T2", first.line(), first.serviceDate(), first.serviceId(), first.brigade(),
                first.directionId(), first.headsign(), first.variant(), first.shapeId(), later);
        var tt = new Timetable(List.of(first, second), java.util.Map.of(first.shapeId(), route.shape()));
        var tr = new VehicleTracker(CFG);
        Status st = null;
        for (int s = -300; s <= 75 * 60; s += 60) {
            st = tr.update(readingAt(route.shape(), 0, s), tt);
        }
        for (double[] p : new double[][] {{300, 75 * 60 + 30}, {700, 75 * 60 + 60}, {1100, 75 * 60 + 120}}) {
            st = tr.update(readingAt(route.shape(), p[0], p[1]), tt);
        }
        assertThat(st.trip().tripId()).isEqualTo("T2");
        assertThat(tr.passages()).isNotEmpty();
        assertThat(st.delayMin()).isLessThan(2.0);
    }

    @Test
    void stopsBeforeTrackingStartedAreUnknownNotInvented() {
        var route = Fixtures.straightRoute();
        var tr = new VehicleTracker(CFG);
        run(tr, route, new double[][] {{1100, 120}, {1300, 140}});
        assertThat(tr.passages()).isEmpty();      // stops 0-2 were passed before we saw the bus
    }

    @Test
    void offRouteVehicleIsUnmatchedWithReason() {
        var route = Fixtures.straightRoute();
        double[] xy = route.shape().pointAt(500);
        double[] ll = Geo.toLatLon(xy[0], xy[1]);
        Status st = new VehicleTracker(CFG).update(new Reading("V1", "134", "1", T0, ll[0] + 0.01, ll[1]), route.tt());
        assertThat(st.status()).isEqualTo(MatchStatus.UNMATCHED);
        assertThat(st.reason().text(Language.PL)).contains("poza trasą");   // ~1.1 km north
    }

    @Test
    void unknownBrigadeAndTimeWindow() {
        var route = Fixtures.straightRoute();
        double[] xy = route.shape().pointAt(500);
        double[] ll = Geo.toLatLon(xy[0], xy[1]);
        assertThat(new VehicleTracker(CFG).update(new Reading("V", "134", "9", T0, ll[0], ll[1]), route.tt()).reason().text(Language.PL))
                .contains("nie ma kursów");
        var late = new Reading("V", "134", "1", T0.plus(Duration.ofHours(3)), ll[0], ll[1]);
        assertThat(new VehicleTracker(CFG).update(late, route.tt()).status()).isEqualTo(MatchStatus.UNMATCHED);
        // the reason shows which hours the loaded timetable has for the brigade, so a stale or wrong day is obvious
        assertThat(new VehicleTracker(CFG).update(late, route.tt()).reason().text(Language.PL)).contains("rozkład tej brygady").contains("kursów");
    }

    @Test
    void lateDepartureFromTerminusShowsRunningDelay() {
        var route = Fixtures.straightRoute();
        Status st = run(new VehicleTracker(CFG), route, new double[][] {{0, 0}, {3, 60}, {1, 180}})[0];   // still there 3 min after departure time
        assertThat(st.status()).isEqualTo(MatchStatus.TENTATIVE);
        assertThat(st.delayMin()).isCloseTo(3.0, within(1e-9));
        assertThat(st.delayNote().text(Language.PL)).contains("nie odjechał");
    }

    /** The straight route's trip run again {@code min} minutes later, as trip {@code id}. */
    private static Trip later(Trip first, String id, int min) {
        List<StopTime> stops = first.stops().stream()
                .map(s -> new StopTime(s.seq(), s.stopId(), s.name(), s.lat(), s.lon(), s.arr().plus(Duration.ofMinutes(min)),
                        s.dep().plus(Duration.ofMinutes(min)), s.alongM(), s.requestStop()))
                .toList();
        return new Trip(id, first.line(), first.serviceDate(), first.serviceId(), first.brigade(), first.directionId(),
                first.headsign(), first.variant(), first.shapeId(), stops);
    }

    @Test
    void appearingAtTheEndOfATripNotStartedYetIsNotAnArrival() {
        var route = Fixtures.straightRoute();   // 11:00-11:04
        var tr = new VehicleTracker(CFG);
        // at the last stop 6 minutes before the trip even starts, then back along the route to its first stop
        Status st = run(tr, route, new double[][] {{2000, -360}})[0];
        assertThat(st.trip().tripId()).isEqualTo("T1");
        assertThat(st.delayMin()).isNull();
        assertThat(tr.passages()).isEmpty();
        st = run(tr, route, new double[][] {{1500, -300}, {800, -200}, {0, -100}, {0, -60}, {0, 0},
                {300, 30}, {700, 75}, {1200, 135}})[0];
        assertThat(st.trip().tripId()).isEqualTo("T1");
        assertThat(tr.passages()).extracting(Passage::index).containsExactly(0, 1, 2);
        assertThat(st.delayMin()).isBetween(-1.0, 1.0);
    }

    @Test
    void drivingByTheStartOfAMuchLaterTripDoesNotStartIt() {
        var route = Fixtures.straightRoute();
        var tt = new Timetable(List.of(later(route.trip(), "T2", 100)), java.util.Map.of("S1", route.shape()));
        var tr = new VehicleTracker(CFG);
        for (double[] p : new double[][] {{0, 0}, {0, 30}, {300, 60}, {700, 90}, {1100, 120}}) {
            tr.update(readingAt(route.shape(), p[0], p[1]), tt);
            assertThat(tr.passages()).isEmpty();
        }
        assertThat(tr.trip()).isNull();
    }

    @Test
    void aBusLateByMoreThanHalfTheHeadwayIsNotPutOnTheNextTripAsEarly() {
        var route = Fixtures.straightRoute();
        var tt = new Timetable(List.of(route.trip(), later(route.trip(), "T2", 30)),
                java.util.Map.of("S1", route.shape()));
        // 1000 m (scheduled 11:02) at 11:18: 16 min late on T1, or 14 min early on T2
        Status st = new VehicleTracker(CFG).update(readingAt(route.shape(), 1000, 18 * 60), tt);
        assertThat(st.trip().tripId()).isEqualTo("T1");
    }

    @Test
    void aJumpAheadAlongTheRouteMakesUpNoStops() {
        var route = Fixtures.straightRoute();
        var tr = new VehicleTracker(CFG);
        Status st = run(tr, route, new double[][] {{0, -20}, {0, 0}, {300, 30}, {1900, 45}})[0];   // 1.6 km in 15 s
        assertThat(tr.passages()).extracting(Passage::index).containsExactly(0);
        assertThat(st.delayMin()).isGreaterThan(-1.0);
        run(tr, route, new double[][] {{400, 60}, {700, 90}});
        assertThat(tr.passages()).extracting(Passage::index).containsExactly(0, 1);
    }

    /** A trip along {@code {x, y}} corners (metres), a stop every 500 m, 1 minute apart from {@code startMin} after T0. */
    private static Trip tripAlong(String id, String shapeId, Polyline shape, int startMin) {
        List<StopTime> stops = new ArrayList<>();
        for (int k = 0; k * 500.0 <= shape.lengthM(); k++) {
            double[] ll = shape.latLonAt(k * 500.0);
            Instant t = T0.plus(Duration.ofMinutes(startMin + k));
            stops.add(new StopTime(k, shapeId + k, shapeId + " " + k, ll[0], ll[1], t, t, k * 500.0, false));
        }
        return new Trip(id, "134", Fixtures.DAY, "S", "1", "0", id, "V", shapeId, stops);
    }

    private static Polyline line(double[][] corners) {
        double[] o = Geo.toXy(52.25, 20.95);
        List<double[]> pts = new ArrayList<>();
        double[] along = new double[corners.length];
        for (int i = 0; i < corners.length; i++) {
            pts.add(Geo.toLatLon(o[0] + corners[i][0], o[1] + corners[i][1]));
            along[i] = i == 0 ? 0 : along[i - 1] + Math.hypot(corners[i][0] - corners[i - 1][0], corners[i][1] - corners[i - 1][1]);
        }
        return new Polyline(pts, along);
    }

    @Test
    void aStreetTheRouteGoesUpAndBackIsNotMovingBackwards() {
        // 1 km east, 1 km north up a street and back on its other side, 1 km east; the trip before ran it the other way
        var out = line(new double[][] {{0, 0}, {1000, 0}, {1000, 1000}, {1010, 1000}, {1010, 0}, {2010, 0}});
        var back = line(new double[][] {{2010, 0}, {1010, 0}, {1010, 1000}, {1000, 1000}, {1000, 0}, {0, 0}});
        var tt = new Timetable(List.of(tripAlong("BEFORE", "B", back, -30), tripAlong("NOW", "A", out, 0)),
                java.util.Map.of("A", out, "B", back));
        var tr = new VehicleTracker(CFG);
        for (int s = 0; s <= 460; s += 20) {   // 8.3 m/s = on time; the GPS shows it on the wrong side of the street
            double[] xy = Geo.toXy(out.latLonAt(s * 500 / 60.0)[0], out.latLonAt(s * 500 / 60.0)[1]);
            double[] ll = Geo.toLatLon(xy[0] + (s / 20 % 2 == 0 ? 12 : -12), xy[1]);
            Status st = tr.update(new Reading("V1", "134", "1", at(s), ll[0], ll[1]), tt);
            assertThat(st.trip().tripId()).isEqualTo("NOW");
            assertThat(st.delayMin() == null || Math.abs(st.delayMin()) < 1).isTrue();
        }
        assertThat(tr.passages()).extracting(Passage::index).contains(4);
    }

    @Test
    void aBusLeavingTheTerminusWithoutAStopTakesTheNextTrip() {
        var out = line(new double[][] {{0, 0}, {2000, 0}});
        var back = line(new double[][] {{2000, 0}, {0, 0}});
        var tt = new Timetable(List.of(tripAlong("OUT", "A", out, 0), tripAlong("BACK", "B", back, 5)),
                java.util.Map.of("A", out, "B", back));
        var tr = new VehicleTracker(CFG);
        Status st = null;
        for (double[] p : new double[][] {{0, 0}, {900, 100}, {1700, 200}, {1960, 230}, {1700, 320}, {1400, 350}, {900, 410}}) {
            st = tr.update(readingAt(out, p[0], p[1]), tt);
        }
        assertThat(st.trip().tripId()).isEqualTo("BACK");
    }

    @Test
    void aTripLeftForMovingBackCanBeTakenAgain() {
        var out = line(new double[][] {{0, 0}, {6000, 0}});
        var back = line(new double[][] {{6000, 0}, {0, 0}});
        var tt = new Timetable(List.of(tripAlong("OUT", "A", out, 0), tripAlong("BACK", "B", back, 13)),
                java.util.Map.of("A", out, "B", back));
        var tr = new VehicleTracker(CFG);
        Status st = null;
        // drives out, a detour takes it back for a while at 12 minutes, then on again
        for (double[] p : new double[][] {{0, 0}, {900, 100}, {2000, 600}, {3000, 720}, {2500, 780}, {2000, 840},
                {2600, 1100}, {3200, 1170}, {4000, 1260}}) {
            st = tr.update(readingAt(out, p[0], p[1]), tt);
        }
        assertThat(st.trip().tripId()).isEqualTo("OUT");
    }

    // ------------------------------------------------------------ real line 134 timetable

    private static Timetable tt134;

    @BeforeAll
    static void loadTimetable() {
        tt134 = new GtfsTimetableSource(TestData.gtfs(), List.of("134")).forDay(LocalDate.of(2026, 12, 6));
    }

    @Test
    void realTimetableShape() {
        List<Trip> trips = tt134.brigadeTrips("134", "1");
        assertThat(trips).hasSize(19);
        assertThat(trips.subList(0, 3)).extracting(Trip::headsign).containsExactly("Metro Marymont", "Olesin", "Metro Marymont");
        for (int i = 0; i + 1 < trips.size(); i++) {
            assertThat(trips.get(i).start()).isBefore(trips.get(i + 1).start());
        }
    }

    /** A synthetic bus driving a real trip {@code delayS} late, one reading every 15 s. */
    private static List<Reading> readingsAlong(String tripId, double delayS) {
        Trip trip = tt134.trips().stream().filter(t -> t.tripId().equals(tripId)).findFirst().orElseThrow();
        var shape = tt134.shapes().get(trip.shapeId());
        Duration delay = Duration.ofMillis(Math.round(delayS * 1000));
        List<Reading> out = new ArrayList<>();
        for (Instant t = trip.start().plus(delay); !t.isAfter(trip.end().plus(delay)); t = t.plusSeconds(15)) {
            Instant sched = t.minus(delay);
            Double along = null;
            for (int i = 0; i + 1 < trip.stops().size(); i++) {
                StopTime a = trip.stops().get(i);
                StopTime b = trip.stops().get(i + 1);
                if (!a.dep().isAfter(sched) && !sched.isAfter(b.arr())) {
                    double f = b.arr().isAfter(a.dep())
                            ? (double) Duration.between(a.dep(), sched).toNanos() / Duration.between(a.dep(), b.arr()).toNanos()
                            : 0;
                    along = a.alongM() + f * (b.alongM() - a.alongM());
                    break;
                }
            }
            if (along != null) {
                double[] xy = shape.pointAt(along);
                double[] ll = Geo.toLatLon(xy[0], xy[1]);
                out.add(new Reading("V", "134", trip.brigade(), t, ll[0], ll[1]));
            }
        }
        return out;
    }

    @Test
    void matchesCorrectDirectionAndMeasuresDelay() {
        String tid = "2026-12-06:134:NdS:2:1225";   // brigade 2, 12:25 towards Metro Marymont
        var tr = new VehicleTracker(CFG);
        List<Status> sts = readingsAlong(tid, 180).stream().map(r -> tr.update(r, tt134)).toList();
        Status mid = sts.get(sts.size() / 2);
        assertThat(mid.trip().tripId()).isEqualTo(tid);
        assertThat(mid.status()).isEqualTo(MatchStatus.CONFIRMED);
        assertThat(mid.delayMin()).isCloseTo(3.0, within(0.3));
    }

    @Test
    void coldStartDuringLayoverPicksNextTrip() {
        // Real position of bus 1918 (brigade 1) parked at Metro Marymont at 12:44, ~140 m short of the last
        // stop point of the 11:55 trip it had just finished; its next trip leaves at 13:11.
        var r = new Reading("1918", "134", "1", Instant.parse("2026-12-06T11:44:11Z"), 52.27187, 20.968279);
        Status st = new VehicleTracker(CFG).update(r, tt134);
        assertThat(st.trip().tripId()).isEqualTo("2026-12-06:134:NdS:1:1311");
        assertThat(st.delayNote().text(Language.PL)).contains("odjazd 13:11");
    }

    @Test
    void handsOverToNextTripAtTerminus() {
        String a = "2026-12-06:134:NdS:1:1111";   // Olesin trip, then back to Metro Marymont
        String b = "2026-12-06:134:NdS:1:1155";
        var tr = new VehicleTracker(CFG);
        List<Reading> ra = readingsAlong(a, 60);
        List<Reading> rb = readingsAlong(b, 0);
        List<Status> sts = ra.stream().map(r -> tr.update(r, tt134)).toList();
        Status arrival = sts.stream().filter(s -> s.trip().tripId().equals(a) && s.lastPassage() != null
                && s.lastPassage().method() == PassageMethod.ARRIVAL).findFirst().orElseThrow();
        assertThat(arrival.lastPassage().delayMin()).isCloseTo(1.0, within(0.2));
        // once parked at the last stop, the next trip (in its pre-departure window) takes over
        Status st = tr.update(rb.getFirst(), tt134);
        assertThat(st.trip().tripId()).isEqualTo(b);
        for (Reading r : rb.subList(1, rb.size())) {
            st = tr.update(r, tt134);
        }
        Reading parked = rb.getLast();
        st = tr.update(new Reading(parked.vehicle(), "134", "1", parked.time().plusSeconds(30), parked.lat(), parked.lon()), tt134);
        // end of the 11:55 trip at Metro Marymont = start of the 13:11 trip: on layover
        assertThat(st.trip().tripId()).endsWith(":1:1311");
    }
}
