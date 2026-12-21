package pl.kiedydojade.app.config;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import pl.kiedydojade.core.forecast.port.SegmentHistory;
import pl.kiedydojade.domain.forecast.SegmentStats;
import pl.kiedydojade.domain.forecast.SegmentTraversal;

/**
 * Lets one forecaster (and its per-day cache of typical times) read each day's preloaded crossings in turn: the
 * backtest points it at the next day's history before judging that day.
 */
final class SwitchingHistory implements SegmentHistory {
    private SegmentHistory current;

    void use(SegmentHistory h) {
        current = h;
    }

    @Override
    public List<SegmentStats> typicalTimes(LocalDate a, LocalDate b) {
        return current.typicalTimes(a, b);
    }

    @Override
    public void forEachTypicalTime(LocalDate a, LocalDate b, java.util.function.Consumer<SegmentStats> row) {
        current.forEachTypicalTime(a, b, row);
    }

    @Override
    public List<SegmentTraversal> crossings(Instant a, Instant b) {
        return current.crossings(a, b);
    }

    @Override
    public Optional<String> dayType(LocalDate day) {
        return current.dayType(day);
    }
}
