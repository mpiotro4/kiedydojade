package pl.kiedydojade.core.forecast;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import pl.kiedydojade.core.forecast.port.SegmentHistory;
import pl.kiedydojade.domain.forecast.SegmentStats;
import pl.kiedydojade.domain.forecast.SegmentTraversal;

/**
 * The crossings of a whole period read once and served from memory. A backtest asks for the live crossings at
 * tens of thousands of moments of one day; one query each would take hours. Typical times and day types are
 * asked once per day anyway and go to the delegate.
 */
public final class PreloadedSegmentHistory implements SegmentHistory {
    private final SegmentHistory delegate;
    private final Instant from;
    private final Instant to;
    private final List<SegmentTraversal> byEnd;

    /** Holds the crossings that ended after {@code from} and at or before {@code to}. */
    public PreloadedSegmentHistory(SegmentHistory delegate, Instant from, Instant to) {
        this.delegate = delegate;
        this.from = from;
        this.to = to;
        this.byEnd = delegate.crossings(from, to).stream()
                .sorted(Comparator.comparing(SegmentTraversal::endedAt)).toList();
    }

    @Override
    public List<SegmentStats> typicalTimes(LocalDate fromDay, LocalDate toDay) {
        return delegate.typicalTimes(fromDay, toDay);
    }

    @Override
    public void forEachTypicalTime(LocalDate fromDay, LocalDate toDay, Consumer<SegmentStats> row) {
        delegate.forEachTypicalTime(fromDay, toDay, row);
    }

    @Override
    public List<SegmentTraversal> crossings(Instant after, Instant upTo) {
        if (after.isBefore(from) || upTo.isAfter(to)) {
            return delegate.crossings(after, upTo);   // outside what was read
        }
        return byEnd.subList(firstEndedAfter(after), firstEndedAfter(upTo));
    }

    @Override
    public Optional<String> dayType(LocalDate day) {
        return delegate.dayType(day);
    }

    /** The index of the first crossing that ended after {@code t}. */
    private int firstEndedAfter(Instant t) {
        int lo = 0, hi = byEnd.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (byEnd.get(mid).endedAt().isAfter(t)) {
                hi = mid;
            } else {
                lo = mid + 1;
            }
        }
        return lo;
    }
}
