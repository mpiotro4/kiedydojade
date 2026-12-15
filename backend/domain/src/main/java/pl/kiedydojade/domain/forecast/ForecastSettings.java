package pl.kiedydojade.domain.forecast;

/**
 * The parameters of the segment model (PLAN.md, stage 3, "Model odcinków").
 *
 * @param historyDays    how many days before the forecast day the typical crossing times come from
 * @param minCrossings   fewer crossings than this at a level of detail: use a coarser level (then the timetable)
 * @param liveWindowMin  crossings that ended at most this long before the forecast count as live data
 * @param liveAgeTauMin  a live crossing's weight falls as exp(-age / this)
 * @param horizonTauMin  the live excess applies to a segment the bus reaches in t minutes with weight exp(-t / this)
 * @param holdEarly      a bus ahead of the timetable waits at the stop until its scheduled departure
 */
public record ForecastSettings(int historyDays, int minCrossings, double liveWindowMin, double liveAgeTauMin,
                               double horizonTauMin, boolean holdEarly) {
    public static final ForecastSettings DEFAULTS = new ForecastSettings(28, 5, 30, 10, 15, true);
}
