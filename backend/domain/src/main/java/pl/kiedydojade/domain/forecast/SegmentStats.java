package pl.kiedydojade.domain.forecast;

/**
 * How long a road segment (two consecutive stops, {@code fromStop} to {@code toStop}) took over past days: the median
 * and the 10th and 90th percentile of the measured crossings, in seconds, and how many crossings they come from.
 * {@code dayGroup} ("weekday", "saturday", "sunday") and {@code slot} (half hour of the local day, 0 to 47) are null
 * where the figures pool all of them, so one segment has a row for each level of detail that has data.
 */
public record SegmentStats(String fromStop, String toStop, String dayGroup, Integer slot,
                           double medianS, double p10S, double p90S, int count) {}
