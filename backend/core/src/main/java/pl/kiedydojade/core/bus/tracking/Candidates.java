package pl.kiedydojade.core.bus.tracking;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import pl.kiedydojade.domain.geo.Geo;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.geo.Projection;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.timetable.Trip;

/** Which trips of a brigade a reading could belong to, and where on each trip's route it is. */
final class Candidates {
    private Candidates() {}

    /**
     * Unfinished trips whose time window covers the reading, plus the next trip if the bus already
     * waits at its first stop (terminus breaks can be longer than the pre-trip window).
     */
    static List<Trip> candidateTrips(List<Trip> trips, Reading r, Set<String> finished, TrackerSettings cfg) {
        return candidateTrips(trips, r, finished, cfg, null);
    }

    /**
     * As above; {@code current} is the trip the bus is already on: it stays a candidate longer after its last
     * arrival ({@code stickyPostMin}), so a bus that is very late is not dropped from its own trip.
     */
    static List<Trip> candidateTrips(List<Trip> trips, Reading r, Set<String> finished, TrackerSettings cfg,
                                     Trip current) {
        Duration pre = Times.minutes(cfg.preMin());
        Duration post = Times.minutes(cfg.postMin());
        Duration stickyPost = Times.minutes(Math.max(cfg.postMin(), cfg.stickyPostMin()));
        List<Trip> cands = new ArrayList<>();
        Trip upcoming = null;
        for (Trip t : trips) {
            if (finished.contains(t.tripId())) {
                continue;
            }
            Duration after = t.equals(current) ? stickyPost : post;
            if (!t.start().minus(pre).isAfter(r.time()) && !r.time().isAfter(t.end().plus(after))) {
                cands.add(t);
            }
            if (upcoming == null && t.start().isAfter(r.time())) {
                upcoming = t;
            }
        }
        if (upcoming != null && !cands.contains(upcoming)) {
            var first = upcoming.stops().getFirst();
            if (Geo.distanceM(r.lat(), r.lon(), first.lat(), first.lon()) <= cfg.maxDistM()) {
                cands.add(upcoming);
            }
        }
        return cands;
    }

    /** Passes of a route this much farther away than the closest one still count: the two sides of a street, GPS noise. */
    private static final double SAME_STREET_M = 40;
    /** Moving back along the route counts this many times as much as moving on. */
    private static final double BACK_WEIGHT = 10;

    /**
     * Where on the route of the trip it is already on the bus is, given its last position there. A route may use a
     * street twice (up to a stop and back, a loop), a few metres apart: the place that continues the ride is taken,
     * not simply the closest one, which would flip between the two and look like driving backwards.
     * In the starting terminus area, where buses shuffle around before leaving, the closest place is taken.
     * {@code reachableM}: how far along the bus can have driven since.
     */
    static Projection projectCurrent(Trip trip, Polyline shape, Reading r, double lastAlong, double reachableM, TrackerSettings cfg) {
        List<Projection> near = sameStreet(shape.passes(r.lat(), r.lon(), lastAlong - 500, lastAlong + 5000, cfg.maxDistM()));
        boolean leftStart = TripChoice.leftStart(trip, lastAlong, cfg);
        Projection best = null;
        double bestCost = Double.POSITIVE_INFINITY;
        for (Projection p : near) {
            double moved = p.alongM() - lastAlong;
            if (moved > reachableM) {
                continue;
            }
            double cost = p.distM();
            if (leftStart) {
                cost += moved < -cfg.minMoveM() ? -moved * BACK_WEIGHT : Math.abs(moved);
            }
            if (cost < bestCost) {
                best = p;
                bestCost = cost;
            }
        }
        return best != null ? best : shape.project(r.lat(), r.lon());
    }

    /** Where on a trip's route a bus not yet on it is: of the places it may be at, the one that fits the timetable best. */
    static Projection projectFresh(Trip trip, Polyline shape, Reading r, TrackerSettings cfg) {
        Projection best = null;
        double bestGap = Double.POSITIVE_INFINITY;
        for (Projection p : sameStreet(shape.passes(r.lat(), r.lon(), Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY,
                cfg.maxDistM()))) {
            double gap = TripChoice.gap(trip, p.alongM(), r.time(), cfg);
            if (gap < bestGap) {
                best = p;
                bestGap = gap;
            }
        }
        return best != null ? best : shape.project(r.lat(), r.lon());
    }

    private static List<Projection> sameStreet(List<Projection> passes) {
        double closest = passes.stream().mapToDouble(Projection::distM).min().orElse(0);
        return passes.stream().filter(p -> p.distM() <= closest + SAME_STREET_M).toList();
    }
}
