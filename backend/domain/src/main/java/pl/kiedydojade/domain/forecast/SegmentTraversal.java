package pl.kiedydojade.domain.forecast;

import java.time.Instant;

/** One measured crossing of a segment by a bus of any line: it left {@code fromStop} at {@code startedAt} and {@code toStop} at {@code endedAt}. */
public record SegmentTraversal(String fromStop, String toStop, String line, Instant startedAt, Instant endedAt) {
    public double travelS() {
        return (endedAt.toEpochMilli() - startedAt.toEpochMilli()) / 1000.0;
    }
}
