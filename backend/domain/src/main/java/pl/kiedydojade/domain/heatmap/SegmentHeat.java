package pl.kiedydojade.domain.heatmap;

/**
 * How long one road segment ({@code fromStop} to {@code toStop}) took in the chosen window, in seconds: the median,
 * 10th and 90th percentile of {@code count} crossings, and the median the timetable gave them ({@code scheduledS},
 * null if none). {@code typicalS} is the segment's median over the same days and lines at any hour of the day, from
 * {@code typicalCount} crossings: the reference the window is compared with.
 */
public record SegmentHeat(String fromStop, String toStop, int count, double medianS, double p10S, double p90S,
                          Double scheduledS, double typicalS, int typicalCount) {}
