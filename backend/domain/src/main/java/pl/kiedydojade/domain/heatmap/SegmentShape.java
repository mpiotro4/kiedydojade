package pl.kiedydojade.domain.heatmap;

import java.util.List;

/**
 * A directed road segment between two consecutive stops of some trip, as drawn on the map: the route shape between
 * the stops ({lat, lon} pairs, a straight line where no shape is known) and the lines that drive it.
 */
public record SegmentShape(String fromStop, String toStop, String fromName, String toName, List<String> lines,
                           List<double[]> points) {}
