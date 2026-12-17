package pl.kiedydojade.domain.forecast;

import java.util.Comparator;
import java.util.List;

/**
 * The parameters of the segment model (PLAN.md, stage 3, "Model odcinków").
 *
 * @param historyDays    how many days before the forecast day the typical crossing times come from
 * @param minCrossings   fewer crossings than this at a level of detail: use a coarser level (then the timetable)
 * @param liveWindowMin  crossings that ended at most this long before the forecast count as live data
 * @param liveAgeTauMin  a live crossing's weight falls as exp(-age / this)
 * @param horizonTauMin  the live excess applies to a segment the bus reaches in t minutes with weight exp(-t / this)
 * @param holdEarly      a bus ahead of the timetable waits at the stop until its scheduled departure
 * @param errorBands     the backtest's measured error at some lead times; the range is never narrower than these
 *                       (interpolated between the lead times); empty: the range is only what the segments' spreads give
 */
public record ForecastSettings(int historyDays, int minCrossings, double liveWindowMin, double liveAgeTauMin,
                               double horizonTauMin, boolean holdEarly, List<ErrorBand> errorBands) {
    public static final ForecastSettings DEFAULTS = new ForecastSettings(28, 5, 30, 10, 15, true);

    public ForecastSettings {
        errorBands = errorBands == null ? List.of()
                : errorBands.stream().sorted(Comparator.comparingDouble(ErrorBand::leadMin)).toList();
    }

    public ForecastSettings(int historyDays, int minCrossings, double liveWindowMin, double liveAgeTauMin,
                            double horizonTauMin, boolean holdEarly) {
        this(historyDays, minCrossings, liveWindowMin, liveAgeTauMin, horizonTauMin, holdEarly, List.of());
    }

    /**
     * The measured error for a forecast made {@code leadMin} ahead: interpolated between the two nearest lead times,
     * the nearest one beyond the ends. Null without bands.
     */
    public ErrorBand bandAt(double leadMin) {
        if (errorBands.isEmpty()) {
            return null;
        }
        ErrorBand prev = errorBands.getFirst();
        if (leadMin <= prev.leadMin()) {
            return prev;
        }
        for (ErrorBand next : errorBands) {
            if (leadMin <= next.leadMin()) {
                double f = (leadMin - prev.leadMin()) / (next.leadMin() - prev.leadMin());
                return new ErrorBand(leadMin, prev.lowMin() + f * (next.lowMin() - prev.lowMin()),
                        prev.highMin() + f * (next.highMin() - prev.highMin()));
            }
            prev = next;
        }
        return prev;
    }
}
