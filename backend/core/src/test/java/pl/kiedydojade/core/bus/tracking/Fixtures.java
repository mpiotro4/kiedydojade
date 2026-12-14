package pl.kiedydojade.core.bus.tracking;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import pl.kiedydojade.domain.geo.Geo;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.geo.TrackPoint;
import pl.kiedydojade.domain.timetable.Trip;

/** Synthetic routes and readings for the tracking tests. */
final class Fixtures {
    static final Instant T0 = Instant.parse("2026-12-06T11:00:00Z");
    static final double LAT = 52.25;
    static final double LON = 20.95;
    static final LocalDate DAY = LocalDate.of(2026, 12, 6);

    private Fixtures() {}

    static Instant at(double seconds) {
        return T0.plusNanos(Math.round(seconds * 1e9));
    }

    /** Trip with a stop every {@code spacing} m, one minute apart; all stops at one place (geometry unused). */
    static Trip trip(String id, int startMin, int n, double spacing) {
        List<StopTime> stops = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            Instant t = T0.plus(Duration.ofMinutes(startMin + k));
            stops.add(new StopTime(k, "s" + k, "Stop " + k, LAT, LON, t, t, k * spacing, false));
        }
        return new Trip(id, "134", DAY, "S", "1", "0", "X", "V", "S", stops);
    }

    static Trip trip(String id, int startMin) {
        return trip(id, startMin, 5, 500.0);
    }

    /** TrackPoints from (seconds after T0, metres along) pairs. */
    static List<TrackPoint> pts(double... pairs) {
        List<TrackPoint> out = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.add(new TrackPoint(at(pairs[i]), pairs[i + 1], 0.0));
        }
        return out;
    }

    /** A 2 km west-to-east line with a stop every 500 m, one minute apart. */
    record Route(Timetable tt, Trip trip, Polyline shape) {}

    static Route straightRoute() {
        double[] origin = Geo.toXy(52.25, 20.95);
        List<double[]> pts = new ArrayList<>();
        double[] along = new double[41];
        for (int i = 0; i < 41; i++) {                      // a vertex every 50 m
            pts.add(Geo.toLatLon(origin[0] + i * 50.0, origin[1]));
            along[i] = i * 50.0;
        }
        Polyline shape = new Polyline(pts, along);
        List<StopTime> stops = new ArrayList<>();
        for (int k = 0; k < 5; k++) {
            double[] xy = shape.pointAt(k * 500.0);
            double[] ll = Geo.toLatLon(xy[0], xy[1]);
            Instant t = T0.plus(Duration.ofMinutes(k));
            stops.add(new StopTime(k, "s" + k, "Stop " + k, ll[0], ll[1], t, t, k * 500.0, k != 0 && k != 4));
        }
        Trip trip = new Trip("T1", "134", DAY, "S", "1", "0", "Wschód", "V", "S1", stops);
        return new Route(new Timetable(List.of(trip), java.util.Map.of("S1", shape)), trip, shape);
    }

    static Reading readingAt(Polyline shape, double along, double seconds) {
        double[] xy = shape.pointAt(along);
        double[] ll = Geo.toLatLon(xy[0], xy[1]);
        return new Reading("V1", "134", "1", at(seconds), ll[0], ll[1]);
    }
}
