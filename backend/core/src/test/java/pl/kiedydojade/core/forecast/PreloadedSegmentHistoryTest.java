package pl.kiedydojade.core.forecast;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.core.forecast.port.SegmentHistory;
import pl.kiedydojade.domain.forecast.SegmentStats;
import pl.kiedydojade.domain.forecast.SegmentTraversal;

class PreloadedSegmentHistoryTest {
    static final Instant T0 = Instant.parse("2026-12-07T09:00:00Z");

    static SegmentTraversal ended(int minute) {
        return new SegmentTraversal("a", "b", "134", T0.plusSeconds(60L * minute - 120), T0.plusSeconds(60L * minute));
    }

    @Test
    void servesWindowsFromOneRead() {
        List<Instant[]> asked = new ArrayList<>();
        var all = List.of(ended(30), ended(10), ended(20), ended(40));
        SegmentHistory db = new SegmentHistory() {
            @Override
            public List<SegmentStats> typicalTimes(LocalDate from, LocalDate to) {
                return List.of();
            }

            @Override
            public List<SegmentTraversal> crossings(Instant from, Instant to) {
                asked.add(new Instant[] {from, to});
                return all.stream().filter(c -> c.endedAt().isAfter(from) && !c.endedAt().isAfter(to)).toList();
            }

            @Override
            public Optional<String> dayType(LocalDate day) {
                return Optional.empty();
            }
        };
        var h = new PreloadedSegmentHistory(db, T0, T0.plusSeconds(3600));
        // after 10 (exclusive) up to 30 (inclusive): 20 and 30
        assertThat(h.crossings(T0.plusSeconds(600), T0.plusSeconds(1800))).extracting(SegmentTraversal::endedAt)
                .containsExactly(T0.plusSeconds(1200), T0.plusSeconds(1800));
        assertThat(h.crossings(T0.plusSeconds(2500), T0.plusSeconds(2600))).isEmpty();
        assertThat(asked).hasSize(1);
        h.crossings(T0.minusSeconds(60), T0.plusSeconds(60));   // outside: goes to the database
        assertThat(asked).hasSize(2);
    }
}
