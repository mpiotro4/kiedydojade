package pl.kiedydojade.core.bus.tracking;

import java.time.Instant;
import java.util.List;
import pl.kiedydojade.domain.geo.Projection;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.geo.TrackPoint;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.timetable.Trip;

/**
 * Which trip the bus is on: stay on the current one, or pick a new one. The choice is sticky. A bus stays
 * on its current trip until it parks at the last stop or drives off from it and a next trip is available
 * (HANDOVER), moves backwards along it, i.e. goes the other way (WRONG_DIRECTION), or is no longer near that
 * trip's route or time window (LOST). Otherwise the current trip is kept (KEEP), also while it waits at the last stop.
 */
final class TripChoice {
    enum Verdict { KEEP, HANDOVER, WRONG_DIRECTION, LOST }

    /** A trip the reading is on route for, and where along it. */
    record OnRoute(Trip trip, Projection proj) {}

    record Assessment(Verdict verdict, OnRoute current) {}

    private TripChoice() {}

    /** Beyond the starting terminus area, where buses shuffle around in layover bays. */
    static boolean leftStart(Trip trip, double along, TrackerSettings cfg) {
        return along > trip.stops().getFirst().alongM() + cfg.terminusRadiusM();
    }

    /** On the road far ahead of the trip's timetable: it is running something else, or not running yet. */
    static boolean tooEarly(Trip trip, double along, Instant now, TrackerSettings cfg) {
        return leftStart(trip, along, cfg) && Times.minutes(now, trip.scheduledAt(along)) > cfg.maxEarlyMin();
    }

    /** How badly being at {@code along} now fits the trip's timetable, seconds; early on the road weighs more than late. */
    static double gap(Trip trip, double along, Instant now, TrackerSettings cfg) {
        double early = Times.seconds(now, trip.scheduledAt(along));
        return early <= 0 ? -early : early * (leftStart(trip, along, cfg) ? cfg.earlyWeight() : 1);
    }

    /** Clearly behind the furthest point of the last few minutes (shuffling in the start area does not count). */
    static boolean movedBackwards(Trip trip, List<TrackPoint> history, double along, Instant now, TrackerSettings cfg) {
        double top = Double.NEGATIVE_INFINITY;
        boolean any = false;
        for (TrackPoint p : history) {
            if (Times.seconds(p.t(), now) <= cfg.backwardsWindowS()) {
                any = true;
                top = Math.max(top, p.along());
            }
        }
        return any && leftStart(trip, top, cfg) && top - along >= cfg.minMoveM();
    }

    static Assessment assessCurrent(Trip trip, List<OnRoute> onRoute, boolean arrived, List<TrackPoint> history,
                                    Instant now, TrackerSettings cfg) {
        OnRoute cur = null;
        for (OnRoute o : onRoute) {
            if (o.trip().equals(trip)) {
                cur = o;
                break;
            }
        }
        if (cur == null) {
            return new Assessment(Verdict.LOST, null);
        }
        double along = cur.proj().alongM();
        if (arrived) {
            boolean parked = along >= trip.stops().getLast().alongM() - cfg.radiusM()
                    || (!history.isEmpty() && Math.abs(along - history.getLast().along()) < cfg.parkedMoveM());
            boolean hasNext = onRoute.stream().anyMatch(o -> !o.trip().equals(trip));
            boolean leaving = along < trip.stops().getLast().alongM() - cfg.terminusRadiusM()   // back along the route without a stop
                    && movedBackwards(trip, history, along, now, cfg);
            return new Assessment((parked || leaving) && hasNext ? Verdict.HANDOVER : Verdict.KEEP, cur);
        }
        if (movedBackwards(trip, history, along, now, cfg)) {
            return new Assessment(Verdict.WRONG_DIRECTION, cur);
        }
        return new Assessment(Verdict.KEEP, cur);
    }

    /**
     * The trip where the bus is closest to its own schedule at its current position; once past the first stop's
     * area, being ahead of it counts {@code earlyWeight} times as much as being behind (a bus 16 minutes late on a
     * half-hourly line is not 14 minutes early on the next trip). Never a trip the bus
     * has already driven to its terminus (e.g. we started while it waits on a layover) unless there is
     * nothing else.
     */
    static OnRoute pickFresh(List<OnRoute> onRoute, Instant now, TrackerSettings cfg) {
        List<OnRoute> notDone = onRoute.stream()
                .filter(o -> o.proj().alongM() < o.trip().stops().getLast().alongM() - cfg.terminusRadiusM())
                .toList();
        List<OnRoute> pool = notDone.isEmpty() ? onRoute : notDone;
        OnRoute best = null;
        double bestGap = Double.POSITIVE_INFINITY;
        for (OnRoute o : pool) {
            double gap = gap(o.trip(), o.proj().alongM(), now, cfg);
            if (best == null || gap < bestGap) {
                best = o;
                bestGap = gap;
            }
        }
        return best;
    }
}
