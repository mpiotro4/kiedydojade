package pl.kiedydojade.domain.geo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

/**
 * A route shape. {@code along} values come from GTFS shape_dist_traveled (km converted to m),
 * so stop positions from stop_times use the same scale.
 */
public final class Polyline {
    private final double[] x;
    private final double[] y;
    private final double[] along;
    private final double lengthM;

    public Polyline(List<double[]> latLons, double[] alongM) {
        if (latLons.size() != alongM.length || alongM.length < 2) {
            throw new IllegalArgumentException("a polyline needs at least 2 points with one along value each");
        }
        int n = alongM.length;
        x = new double[n];
        y = new double[n];
        for (int i = 0; i < n; i++) {
            double[] xy = Geo.toXy(latLons.get(i)[0], latLons.get(i)[1]);
            x[i] = xy[0];
            y[i] = xy[1];
        }
        along = alongM.clone();
        lengthM = along[n - 1];
    }

    public double lengthM() {
        return lengthM;
    }

    public Projection project(double lat, double lon) {
        return project(lat, lon, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
    }

    /**
     * Closest point on the polyline, only looking at segments within [loM, hiM] along it
     * (avoids snapping to the other side of a loop).
     */
    public Projection project(double lat, double lon, double loM, double hiM) {
        double[] p = Geo.toXy(lat, lon);
        double bestDist = Double.POSITIVE_INFINITY;
        double bestAlong = 0.0;
        for (int i = 0; i < x.length - 1; i++) {
            if (along[i + 1] < loM || along[i] > hiM) {
                continue;
            }
            Projection s = onSegment(p, i);
            if (s.distM() < bestDist) {
                bestDist = s.distM();
                bestAlong = s.alongM();
            }
        }
        return new Projection(bestDist, bestAlong);
    }

    /**
     * Every place within [loM, hiM] where the line passes the point at most {@code maxDistM} away (the closest point
     * of each pass), in order along the line. A route that goes up a street and back has two there.
     */
    public List<Projection> passes(double lat, double lon, double loM, double hiM, double maxDistM) {
        double[] p = Geo.toXy(lat, lon);
        List<Projection> out = new ArrayList<>();
        Projection prev = null;
        boolean approaching = true;
        for (int i = 0; i < x.length - 1; i++) {
            if (along[i + 1] < loM || along[i] > hiM) {
                continue;
            }
            Projection cur = onSegment(p, i);
            if (prev != null) {
                if (cur.distM() > prev.distM()) {
                    if (approaching && prev.distM() <= maxDistM) {
                        out.add(prev);
                    }
                    approaching = false;
                } else if (cur.distM() < prev.distM()) {
                    approaching = true;
                }
            }
            prev = cur;
        }
        if (prev != null && approaching && prev.distM() <= maxDistM) {
            out.add(prev);
        }
        return out;
    }

    private Projection onSegment(double[] p, int i) {
        double dx = x[i + 1] - x[i];
        double dy = y[i + 1] - y[i];
        double seg2 = dx * dx + dy * dy;
        double f = seg2 == 0 ? 0.0 : Math.max(0.0, Math.min(1.0, ((p[0] - x[i]) * dx + (p[1] - y[i]) * dy) / seg2));
        return new Projection(Math.hypot(p[0] - (x[i] + f * dx), p[1] - (y[i] + f * dy)),
                along[i] + f * (along[i + 1] - along[i]));
    }

    /** The distance of each point from the start, metres. */
    public double[] alongM() {
        return along.clone();
    }

    /** {lat, lon} at a given distance along (clamped to the shape). */
    public double[] latLonAt(double alongM) {
        double[] xy = pointAt(Math.max(0.0, Math.min(alongM, lengthM)));
        return Geo.toLatLon(xy[0], xy[1]);
    }

    /** The shape as {lat, lon} pairs. */
    public List<double[]> latLons() {
        double[][] out = new double[x.length][];
        for (int i = 0; i < x.length; i++) {
            out[i] = Geo.toLatLon(x[i], y[i]);
        }
        return Arrays.asList(out);
    }

    /**
     * The shape as {lat, lon} pairs without the points it does not need: every dropped point is within
     * {@code toleranceM} of the line that is left (Douglas-Peucker). For drawing; matching uses all points.
     */
    public List<double[]> simplifiedLatLons(double toleranceM) {
        boolean[] keep = new boolean[x.length];
        keep[0] = true;
        keep[x.length - 1] = true;
        Deque<int[]> spans = new ArrayDeque<>();
        spans.push(new int[] {0, x.length - 1});
        while (!spans.isEmpty()) {
            int[] span = spans.pop();
            int farthest = -1;
            double max = toleranceM;
            for (int i = span[0] + 1; i < span[1]; i++) {
                double d = distanceToSegment(i, span[0], span[1]);
                if (d > max) {
                    max = d;
                    farthest = i;
                }
            }
            if (farthest >= 0) {
                keep[farthest] = true;
                spans.push(new int[] {span[0], farthest});
                spans.push(new int[] {farthest, span[1]});
            }
        }
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < x.length; i++) {
            if (keep[i]) {
                out.add(Geo.toLatLon(x[i], y[i]));
            }
        }
        return out;
    }

    /** Metres from point {@code i} to the segment between points {@code a} and {@code b}. */
    private double distanceToSegment(int i, int a, int b) {
        double dx = x[b] - x[a];
        double dy = y[b] - y[a];
        double seg2 = dx * dx + dy * dy;
        double f = seg2 == 0 ? 0.0 : Math.max(0.0, Math.min(1.0, ((x[i] - x[a]) * dx + (y[i] - y[a]) * dy) / seg2));
        return Math.hypot(x[i] - (x[a] + f * dx), y[i] - (y[a] + f * dy));
    }

    /** Direction of travel at a point along the line, degrees clockwise from north. */
    public double bearingAt(double alongM) {
        double span = 15.0;
        double[] a = pointAt(Math.max(0.0, alongM - span));
        double[] b = pointAt(Math.min(lengthM, alongM + span));
        double deg = Math.toDegrees(Math.atan2(b[0] - a[0], b[1] - a[1]));
        return ((deg % 360) + 360) % 360;
    }

    /** {x, y} at a given distance along. */
    public double[] pointAt(double alongM) {
        int i = Math.max(0, Math.min(bisectRight(alongM) - 1, along.length - 2));
        double a0 = along[i];
        double a1 = along[i + 1];
        double f = a1 == a0 ? 0.0 : (alongM - a0) / (a1 - a0);
        return new double[] {x[i] + f * (x[i + 1] - x[i]), y[i] + f * (y[i + 1] - y[i])};
    }

    /** Index after the last element <= v (Python's bisect_right). */
    private int bisectRight(double v) {
        int lo = 0;
        int hi = along.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (v < along[mid]) {
                hi = mid;
            } else {
                lo = mid + 1;
            }
        }
        return lo;
    }
}
