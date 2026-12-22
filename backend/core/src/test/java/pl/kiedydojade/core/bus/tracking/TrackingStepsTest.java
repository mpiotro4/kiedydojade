package pl.kiedydojade.core.bus.tracking;

import static org.assertj.core.api.Assertions.assertThat;
import static pl.kiedydojade.core.bus.tracking.Fixtures.LAT;
import static pl.kiedydojade.core.bus.tracking.Fixtures.LON;
import static pl.kiedydojade.core.bus.tracking.Fixtures.T0;
import static pl.kiedydojade.core.bus.tracking.Fixtures.at;
import static pl.kiedydojade.core.bus.tracking.Fixtures.pts;
import static pl.kiedydojade.core.bus.tracking.Fixtures.trip;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.domain.enums.MatchStatus;
import pl.kiedydojade.domain.bus.Passage;
import pl.kiedydojade.domain.enums.PassageMethod;
import pl.kiedydojade.domain.geo.Projection;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.bus.Status;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.core.bus.tracking.TripChoice.OnRoute;
import pl.kiedydojade.core.bus.tracking.TripChoice.Verdict;
import pl.kiedydojade.domain.enums.Language;

/** The tracking steps on their own: candidates, trip choice, passages, status. */
class TrackingStepsTest {
    private static final TrackerSettings CFG = TrackerSettings.defaults();

    private static OnRoute on(Trip t, double along) {
        return new OnRoute(t, new Projection(5, along));
    }

    // ------------------------------------------------------------ candidates

    @Test
    void candidatesUseTimeWindowAndSkipFinished() {
        Trip a = trip("A", 0);
        Trip b = trip("B", 60);
        Trip c = trip("C", 200);
        Reading r = new Reading("V", "134", "1", at(50 * 60), LAT + 0.01, LON);   // ~1.1 km from all first stops
        // A ends 11:04, window until 11:44 -> out; B starts 12:00, window from 11:40 -> in
        assertThat(Candidates.candidateTrips(List.of(a, b, c), r, Set.of(), CFG)).containsExactly(b);
        assertThat(Candidates.candidateTrips(List.of(a, b, c), r, Set.of("B"), CFG)).isEmpty();
    }

    @Test
    void candidatesIncludeNextTripWhenWaitingAtItsFirstStop() {
        Trip a = trip("A", 0);
        Trip b = trip("B", 90);
        Reading r = new Reading("V", "134", "1", at(50 * 60), LAT, LON);   // at B's first stop, 40 min early
        assertThat(Candidates.candidateTrips(List.of(a, b), r, Set.of(), CFG)).containsExactly(b);
    }

    // ------------------------------------------------------------ trip choice

    @Test
    void keepCurrentWhileDrivingForward() {
        Trip a = trip("A", 0);
        Trip b = trip("B", 10);
        var res = TripChoice.assessCurrent(a, List.of(on(a, 900), on(b, 100)), false, pts(0, 600, 15, 750), at(30), CFG);
        assertThat(res.verdict()).isEqualTo(Verdict.KEEP);
        assertThat(res.current().trip()).isEqualTo(a);
    }

    @Test
    void wrongDirectionWhenMovingBackwardsBeyondStartArea() {
        Trip a = trip("A", 0);
        var res = TripChoice.assessCurrent(a, List.of(on(a, 400)), false, pts(0, 700, 15, 600), at(30), CFG);
        assertThat(res.verdict()).isEqualTo(Verdict.WRONG_DIRECTION);
    }

    @Test
    void shufflingInStartTerminusIsNotWrongDirection() {
        Trip a = trip("A", 0);
        var res = TripChoice.assessCurrent(a, List.of(on(a, 10)), false, pts(0, 150, 15, 120), at(30), CFG);
        assertThat(res.verdict()).isEqualTo(Verdict.KEEP);
    }

    @Test
    void arrivedHandsOverOnlyWhenParkedAndNextTripExists() {
        Trip a = trip("A", 0);
        Trip b = trip("B", 10);
        var now = T0.plus(Duration.ofMinutes(6));
        var hist = pts(0, 1750, 15, 1800);        // arrived at the terminus (parked in a bay 200 m short)
        var rolling = List.of(on(a, 1850), on(b, 0));     // still covering the last stretch
        var standing = List.of(on(a, 1805), on(b, 0));
        assertThat(TripChoice.assessCurrent(a, rolling, true, hist, now, CFG).verdict()).isEqualTo(Verdict.KEEP);
        assertThat(TripChoice.assessCurrent(a, standing, true, hist, now, CFG).verdict()).isEqualTo(Verdict.HANDOVER);
        assertThat(TripChoice.assessCurrent(a, standing.subList(0, 1), true, hist, now, CFG).verdict())
                .isEqualTo(Verdict.KEEP);         // no next trip: stay
    }

    @Test
    void lostWhenCurrentTripNotOnRoute() {
        Trip a = trip("A", 0);
        Trip b = trip("B", 10);
        var res = TripChoice.assessCurrent(a, List.of(on(b, 0)), false, List.of(), T0, CFG);
        assertThat(res.verdict()).isEqualTo(Verdict.LOST);
        assertThat(res.current()).isNull();
    }

    @Test
    void freshPickIsClosestToScheduleAndSkipsFinishedTrips() {
        Trip a = trip("A", 0);
        Trip b = trip("B", 10);
        var now = at(4 * 60);
        // bus at 1900 m on A (A done) or at 0 m on B (scheduled 11:10)
        assertThat(TripChoice.pickFresh(List.of(on(a, 1900), on(b, 0)), now, CFG).trip()).isEqualTo(b);
        assertThat(TripChoice.pickFresh(List.of(on(a, 1000), on(b, 0)), now, CFG).trip()).isEqualTo(a);   // A mid-way
    }

    // ------------------------------------------------------------ passages

    private static List<Object> summary(List<Passage> ps) {
        return ps.stream().map(p -> (Object) (p.index() + ":" + p.method())).toList();
    }

    @Test
    void dwellThenInterpolatedPassages() {
        Trip a = trip("A", 0);
        var hist = pts(0, 0, 30, 0, 45, 250, 60, 490, 90, 510, 105, 700);
        var first = Passages.detect(a, hist, 0, null, CFG);
        assertThat(summary(first.passages())).containsExactly("0:DWELL", "1:DWELL");
        assertThat(first.passages().get(1).actual()).isEqualTo(at(90));
        assertThat(first.nextIdx()).isEqualTo(2);
        var more = new java.util.ArrayList<>(hist);
        more.addAll(pts(120, 1300));
        var second = Passages.detect(a, more, 2, first.passages().getLast().actual(), CFG);
        assertThat(summary(second.passages())).containsExactly("2:INTERPOLATED");
        assertThat(second.passages().getFirst().actual()).isEqualTo(at(105 + 15 * 300 / 600.0));
    }

    @Test
    void startTerminusLeftOnlyBeyondItsArea() {
        Trip a = trip("A", 0);
        var none = Passages.detect(a, pts(0, 0, 30, 0, 45, 150), 0, null, CFG);
        assertThat(none.passages()).isEmpty();
        assertThat(none.nextIdx()).isZero();
        var res = Passages.detect(a, pts(0, 0, 30, 0, 45, 150, 60, 250), 0, null, CFG);
        assertThat(res.passages()).hasSize(1);
        assertThat(res.passages().getFirst().method()).isEqualTo(PassageMethod.DWELL);
        assertThat(res.passages().getFirst().actual()).isEqualTo(at(30));
        assertThat(res.nextIdx()).isEqualTo(1);
    }

    @Test
    void singleReadingAtAStopGivesNoTime() {
        Trip a = trip("A", 0);   // seen once at stop 0, then beyond it: nothing to interpolate from
        var res = Passages.detect(a, pts(0, 0, 15, 250), 0, null, CFG);
        assertThat(res.passages()).isEmpty();
        assertThat(res.nextIdx()).isEqualTo(1);
    }

    @Test
    void terminusArrivalParkedInBayShortOfStop() {
        Trip a = trip("A", 0);   // last stop at 2000 m
        var res = Passages.detect(a, pts(0, 1850, 15, 1860), 4, null, CFG);
        assertThat(res.passages()).hasSize(1);
        assertThat(res.passages().getFirst().method()).isEqualTo(PassageMethod.ARRIVAL);
        assertThat(res.passages().getFirst().actual()).isEqualTo(T0);
        assertThat(res.nextIdx()).isEqualTo(5);
    }

    // ------------------------------------------------------------ status

    @Test
    void statusConfirmedAndDelayFromLastPassage() {
        Trip a = trip("A", 0);
        var hist = pts(0, 0, 30, 0, 90, 260, 100, 560);
        var detected = Passages.detect(a, hist, 0, null, CFG);
        assertThat(summary(detected.passages())).containsExactly("0:DWELL", "1:INTERPOLATED");
        Status st = StatusBuilder.build(a, new Projection(3, 560), hist, 560, detected.passages(), false, null, at(100), CFG);
        assertThat(st.status()).isEqualTo(MatchStatus.CONFIRMED);
        // left on time + 30 s: the other 8 s were lost on the way to stop 1
        assertThat(st.enRouteMin()).isEqualTo(8 / 60.0, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(st.delayMin()).isEqualTo((98 - 60) / 60.0, org.assertj.core.data.Offset.offset(1e-9));   // passed at 98 s, scheduled 60 s
    }

    @Test
    void statusAtStartTerminusBeforeDepartureMentionsPreviousTrip() {
        Trip a = trip("A", 10);
        Status st = StatusBuilder.build(a, new Projection(3, 0), pts(0, 0), 0, List.of(), false, 2.5, T0, CFG);
        assertThat(st.status()).isEqualTo(MatchStatus.TENTATIVE);
        assertThat(st.delayMin()).isNull();
        assertThat(st.enRouteMin()).isNull();
        assertThat(st.delayNote().text(Language.PL)).isEqualTo("na pętli, odjazd 12:10 (poprzedni kurs: +2.5 min)");
    }
}
