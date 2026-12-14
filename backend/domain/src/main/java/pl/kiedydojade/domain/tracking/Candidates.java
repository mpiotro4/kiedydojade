package pl.kiedydojade.domain.tracking;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import pl.kiedydojade.domain.model.Geo;
import pl.kiedydojade.domain.model.Polyline;
import pl.kiedydojade.domain.model.Projection;
import pl.kiedydojade.domain.model.Reading;
import pl.kiedydojade.domain.model.Times;
import pl.kiedydojade.domain.model.TrackerSettings;
import pl.kiedydojade.domain.model.Trip;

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

    /**
     * Project the reading onto a trip's shape. For the trip the bus is already on, {@code nearAlong} (its
     * last position) restricts the search to just around it, so a looping route does not snap the bus to
     * the other side of the loop.
     */
    static Projection projectOnto(Polyline shape, Reading r, Double nearAlong, TrackerSettings cfg) {
        if (nearAlong != null) {
            Projection p = shape.project(r.lat(), r.lon(), nearAlong - 500, nearAlong + 5000);
            if (p.distM() <= cfg.maxDistM()) {
                return p;
            }
        }
        return shape.project(r.lat(), r.lon());
    }
}
