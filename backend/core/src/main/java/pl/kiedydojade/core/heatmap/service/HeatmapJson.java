package pl.kiedydojade.core.heatmap.service;

import java.util.List;

/** The heatmap page's JSON (snake_case on the wire). Times in seconds. */
public final class HeatmapJson {
    private HeatmapJson() {}

    /** A segment as drawn: {@code points} are {lat, lon} pairs from {@code from} to {@code to}. */
    public record Segment(String from, String to, String fromName, String toName, List<String> lines,
                          List<double[]> points) {}

    /** {@code lines}: the collected lines, in the configured order (the line filter's choices). */
    public record Segments(List<String> lines, List<Segment> segments) {}

    /**
     * One segment's figures in the window: {@code n} crossings with their median and 10th/90th percentile,
     * the timetable's median ({@code scheduled_s}, null if unknown) and the all-day median of the same days
     * ({@code typical_s}, from {@code typical_n} crossings).
     */
    public record Cell(String from, String to, int n, double medianS, double p10S, double p90S, Double scheduledS,
                       double typicalS, int typicalN) {}

    /**
     * The filter as applied ({@code to} inclusive, {@code days}: weekday, saturday, sunday or all; half hours
     * {@code slot_from} to {@code slot_to}, exclusive), and below {@code min_n} crossings a figure is shown as unsure.
     */
    public record Heat(String from, String to, String days, int slotFrom, int slotTo, String line, int minN,
                       List<Cell> segments) {}
}
