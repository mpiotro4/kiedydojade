package pl.kiedydojade.domain.model;

import java.util.Arrays;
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
            double a0 = along[i];
            double a1 = along[i + 1];
            if (a1 < loM || a0 > hiM) {
                continue;
            }
            double dx = x[i + 1] - x[i];
            double dy = y[i + 1] - y[i];
            double seg2 = dx * dx + dy * dy;
            double f = seg2 == 0 ? 0.0 : Math.max(0.0, Math.min(1.0, ((p[0] - x[i]) * dx + (p[1] - y[i]) * dy) / seg2));
            double d = Math.hypot(p[0] - (x[i] + f * dx), p[1] - (y[i] + f * dy));
            if (d < bestDist) {
                bestDist = d;
                bestAlong = a0 + f * (a1 - a0);
            }
        }
        return new Projection(bestDist, bestAlong);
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
