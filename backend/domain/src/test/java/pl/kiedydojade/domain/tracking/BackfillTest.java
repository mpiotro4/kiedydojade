package pl.kiedydojade.domain.tracking;

import static org.assertj.core.api.Assertions.assertThat;
import static pl.kiedydojade.domain.tracking.Fixtures.readingAt;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.domain.model.StoredPosition;
import pl.kiedydojade.domain.model.TrackerSettings;

class BackfillTest {
    private static final TrackerSettings CFG = TrackerSettings.defaults();
    private static final double[][] PATH = {{100, 0}, {500, 60}, {1000, 120}, {1500, 180}, {1900, 235}};   // {metres along, seconds}

    private static List<StoredPosition> stored(Fixtures.Route route, String tripOfFirstTwo) {
        List<StoredPosition> out = new ArrayList<>();
        for (int i = 0; i < PATH.length; i++) {
            out.add(new StoredPosition(readingAt(route.shape(), PATH[i][0], PATH[i][1]), i < 2 ? tripOfFirstTwo : null));
        }
        return out;
    }

    @Test
    void unmatchedRowsGetTheTripAndTheStopsPassedOnTheWay() {
        var route = Fixtures.straightRoute();
        var result = new Backfill(CFG).replay(stored(route, null), route.tt());

        assertThat(result.replayed()).isEqualTo(5);
        assertThat(result.wereUnmatched()).isEqualTo(5);
        assertThat(result.rematched()).hasSize(5).allMatch(o -> o.ourTripId().equals("T1"))
                .allMatch(o -> o.matcherVersion() == Processor.MATCHER_VERSION);
        assertThat(result.stillUnmatched()).isZero();
        assertThat(result.withPassages()).isEmpty();
        assertThat(result.rematched().stream().mapToInt(o -> o.passages().size()).sum()).isPositive();
    }

    @Test
    void rowsThatAlreadyHadATripAreNotRewrittenButTheirPassagesAreOffered() {
        var route = Fixtures.straightRoute();
        var result = new Backfill(CFG).replay(stored(route, "T1"), route.tt());

        assertThat(result.wereUnmatched()).isEqualTo(3);
        assertThat(result.rematched()).hasSize(3);
        assertThat(result.rematched()).extracting(o -> o.reading().time())
                .doesNotContainAnyElementsOf(stored(route, "T1").subList(0, 2).stream().map(s -> s.reading().time()).toList());
    }

    @Test
    void newMatchesAreComparedWithTheTripGtfsRtGave() {
        var route = Fixtures.straightRoute();
        var rows = List.of(
                new StoredPosition(readingAt(route.shape(), 100, 0), null, "T1"),
                new StoredPosition(readingAt(route.shape(), 500, 60), null, "OTHER"),
                new StoredPosition(readingAt(route.shape(), 1000, 120), null, null));
        var result = new Backfill(CFG).replay(rows, route.tt());

        assertThat(result.rtCompared()).isEqualTo(2);
        assertThat(result.rtAgree()).isEqualTo(1);
    }

    @Test
    void readingsOutsideTheTimetableStayWithoutATrip() {
        var route = Fixtures.straightRoute();
        var late = new StoredPosition(readingAt(route.shape(), 100, 20_000), null);   // hours after the only trip
        var result = new Backfill(CFG).replay(List.of(late), route.tt());

        assertThat(result.rematched()).isEmpty();
        assertThat(result.stillUnmatched()).isEqualTo(1);
    }
}
