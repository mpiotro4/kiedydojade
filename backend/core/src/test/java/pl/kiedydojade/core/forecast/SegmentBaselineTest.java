package pl.kiedydojade.core.forecast;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.domain.forecast.SegmentStats;

class SegmentBaselineTest {
    /** 2026-12-07 07:45 UTC = 08:45 in Warsaw: half hour 17. */
    static final Instant AT = Instant.parse("2026-12-07T07:45:00Z");

    static SegmentStats row(String group, Integer slot, double median, int count) {
        return new SegmentStats("A", "B", group, slot, median, median - 10, median + 10, count);
    }

    @Test
    void takesTheFinestLevelThatHasEnoughCrossings() {
        var b = new SegmentBaseline(List.of(row("weekday", 17, 60, 9), row(null, 17, 61, 9), row("weekday", null, 62, 9),
                row(null, null, 63, 9)), 5);
        assertThat(b.lookup("A", "B", "weekday", AT)).get().extracting(SegmentStats::medianS).isEqualTo(60.0);
        assertThat(b.lookup("A", "B", "saturday", AT)).get().extracting(SegmentStats::medianS).isEqualTo(61.0);
        assertThat(b.lookup("A", "B", "weekday", AT.plusSeconds(3 * 3600))).get().extracting(SegmentStats::medianS)
                .isEqualTo(62.0);
        assertThat(b.lookup("A", "B", "saturday", AT.plusSeconds(3 * 3600))).get().extracting(SegmentStats::medianS)
                .isEqualTo(63.0);
    }

    @Test
    void skipsLevelsWithTooFewCrossingsAndUnknownSegments() {
        var b = new SegmentBaseline(List.of(row("weekday", 17, 60, 4), row(null, null, 63, 9)), 5);
        assertThat(b.lookup("A", "B", "weekday", AT)).get().extracting(SegmentStats::medianS).isEqualTo(63.0);
        assertThat(b.lookup("A", "X", "weekday", AT)).isEmpty();
        assertThat(new SegmentBaseline(List.of(row(null, null, 63, 4)), 5).lookup("A", "B", "weekday", AT)).isEmpty();
    }

    @Test
    void aLaterRowWithTheSameKeyWins() {
        var b = new SegmentBaseline(List.of(row("weekday", 17, 60, 9), row("weekday", 17, 70, 9)), 5);
        assertThat(b.lookup("A", "B", "weekday", AT)).get().extracting(SegmentStats::medianS).isEqualTo(70.0);
    }
}
