package pl.kiedydojade.core.heatmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import pl.kiedydojade.domain.enums.Precision;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.heatmap.SegmentShape;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.timetable.Trip;

/**
 * The road segments of a timetable drawn along the route: every pair of consecutive stops of a trip (as in the
 * {@code segments} view, V7) once, cut out of the route shape between the two stops. Lines and variants that share
 * a segment can place the stops a few metres apart on different shapes, so the cut most trips use is drawn.
 */
public final class SegmentShapes {
    private SegmentShapes() {}

    public static List<SegmentShape> of(Timetable tt) {
        Map<String, Acc> bySegment = new LinkedHashMap<>();
        for (Trip trip : tt.trips()) {
            List<StopTime> stops = trip.stops();
            for (int i = 1; i < stops.size(); i++) {
                StopTime a = stops.get(i - 1);
                StopTime b = stops.get(i);
                if (a.stopId().equals(b.stopId())) {
                    continue;
                }
                Acc acc = bySegment.computeIfAbsent(a.stopId() + '>' + b.stopId(), k -> new Acc(a, b));
                acc.lines.add(trip.line());
                acc.cuts.merge(new Cut(trip.shapeId(), a.alongM(), b.alongM()), 1, Integer::sum);
            }
        }
        Map<String, List<double[]>> shapePoints = new HashMap<>();
        List<SegmentShape> out = new ArrayList<>(bySegment.size());
        for (Acc acc : bySegment.values()) {
            Cut cut = null;
            for (var e : acc.cuts.entrySet()) {
                if (cut == null || e.getValue() > acc.cuts.get(cut)) {
                    cut = e.getKey();
                }
            }
            out.add(new SegmentShape(acc.a.stopId(), acc.b.stopId(), acc.a.name(), acc.b.name(),
                    List.copyOf(acc.lines), points(acc.a, acc.b, cut, tt.shapes(), shapePoints)));
        }
        return out;
    }

    /** The shape between the two stops, or a straight line between them where the shape is missing or runs back. */
    static List<double[]> points(StopTime a, StopTime b, Cut cut, Map<String, Polyline> shapes,
                                 Map<String, List<double[]>> shapePoints) {
        Polyline shape = cut.shapeId() == null ? null : shapes.get(cut.shapeId());
        if (shape == null || !(cut.toM() > cut.fromM())) {
            return List.of(point(a.lat(), a.lon()), point(b.lat(), b.lon()));
        }
        double[] along = shape.alongM();
        List<double[]> latLons = shapePoints.computeIfAbsent(cut.shapeId(), k -> shape.latLons());
        List<double[]> out = new ArrayList<>();
        double[] start = shape.latLonAt(cut.fromM());
        out.add(point(start[0], start[1]));
        for (int i = 0; i < along.length; i++) {
            if (along[i] > cut.fromM() && along[i] < cut.toM()) {
                out.add(point(latLons.get(i)[0], latLons.get(i)[1]));
            }
        }
        double[] end = shape.latLonAt(cut.toM());
        out.add(point(end[0], end[1]));
        return out;
    }

    private static double[] point(double lat, double lon) {
        return new double[] {Precision.COORDINATE.round(lat), Precision.COORDINATE.round(lon)};
    }

    /** Where a trip's shape puts the two stops. */
    record Cut(String shapeId, double fromM, double toM) {}

    private static final class Acc {
        final StopTime a;
        final StopTime b;
        final TreeSet<String> lines = new TreeSet<>();
        final Map<Cut, Integer> cuts = new LinkedHashMap<>();

        Acc(StopTime a, StopTime b) {
            this.a = a;
            this.b = b;
        }
    }
}
