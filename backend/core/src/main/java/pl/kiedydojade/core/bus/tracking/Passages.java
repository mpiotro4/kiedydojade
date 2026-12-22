package pl.kiedydojade.core.bus.tracking;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import pl.kiedydojade.domain.bus.Passage;
import pl.kiedydojade.domain.enums.PassageMethod;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.geo.TrackPoint;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.timetable.Trip;

/**
 * Stop passages: when did the bus leave each stop (or reach the last one). Every reading is projected onto
 * the trip shape, so all decisions use distance along the route. A stop is passed once the bus is more than
 * {@code radiusM} beyond it. The departure time is the last reading within {@code radiusM} of the stop if the
 * bus stood there (at least 2 readings, at least {@code dwellMinS}); otherwise it is interpolated between the
 * readings on either side of the stop. Stops passed before tracking started get no time rather than an
 * invented one.
 *
 * <p>Termini: the first stop counts as left only beyond the whole terminus area; the last stop records an
 * arrival when the bus reaches the stop point or stops in a bay up to {@code terminusRadiusM} short of it, and was
 * seen further back on the route before.
 */
final class Passages {
    /** New passages and the index of the next stop still ahead. */
    record Detected(List<Passage> passages, int nextIdx) {}

    private Passages() {}

    static Instant interpolateTime(List<TrackPoint> history, double target, Instant since) {
        List<TrackPoint> pts = history.stream().filter(p -> since == null || !p.t().isBefore(since)).toList();
        for (int i = 0; i + 1 < pts.size(); i++) {
            TrackPoint a = pts.get(i);
            TrackPoint b = pts.get(i + 1);
            if (a.along() < target && target <= b.along()) {
                return Times.lerp(a.t(), b.t(), (target - a.along()) / (b.along() - a.along()));
            }
        }
        return null;
    }

    private static boolean seenOnTheWay(StopTime last, List<TrackPoint> history, TrackerSettings cfg) {
        return history.stream().anyMatch(p -> p.along() < last.alongM() - cfg.terminusRadiusM());
    }

    private static Instant terminusArrival(StopTime s, List<TrackPoint> history, Instant since, TrackerSettings cfg) {
        TrackPoint cur = history.getLast();
        TrackPoint prev = history.size() >= 2 ? history.get(history.size() - 2) : null;
        if (cur.along() >= s.alongM() - cfg.radiusM()) {                    // reached the stop point
            Instant t = interpolateTime(history, Math.min(cur.along(), s.alongM()), since);
            return t != null ? t : cur.t();
        }
        if (prev != null && cur.along() >= s.alongM() - cfg.terminusRadiusM()
                && Math.abs(cur.along() - prev.along()) < cfg.parkedMoveM()) {  // parked in a bay short of it
            return prev.t();
        }
        return null;
    }

    private static Passage departure(StopTime s, int index, List<TrackPoint> history, Instant since,
                                     TrackerSettings cfg) {
        List<TrackPoint> inZone = history.stream()
                .filter(p -> Math.abs(p.along() - s.alongM()) <= cfg.radiusM() && (since == null || !p.t().isBefore(since)))
                .toList();
        if (inZone.size() >= 2 && Times.seconds(inZone.getFirst().t(), inZone.getLast().t()) >= cfg.dwellMinS()) {
            return new Passage(s, index, inZone.getLast().t(), PassageMethod.DWELL);
        }
        Instant t = interpolateTime(history, s.alongM(), since);
        return t != null ? new Passage(s, index, t, PassageMethod.INTERPOLATED) : null;
    }

    /**
     * Stops from {@code nextIdx} on that the latest reading shows as passed. {@code since} is the time of the
     * previous passage: older readings are ignored.
     */
    static Detected detect(Trip trip, List<TrackPoint> history, int nextIdx, Instant since, TrackerSettings cfg) {
        TrackPoint cur = history.getLast();
        List<Passage> fresh = new ArrayList<>();
        int last = trip.stops().size() - 1;
        while (nextIdx <= last) {
            StopTime s = trip.stops().get(nextIdx);
            if (nextIdx == last) {
                Instant t = terminusArrival(s, history, since, cfg);
                // a bus that turns up at the last stop before the trip has even started did not drive it
                if (t != null && (seenOnTheWay(s, history, cfg) || !trip.start().isAfter(cur.t()))) {
                    if (seenOnTheWay(s, history, cfg)) {   // otherwise it is over, at a time we do not know
                        fresh.add(new Passage(s, nextIdx, t, PassageMethod.ARRIVAL));
                    }
                    nextIdx++;
                }
                break;
            }
            double leaveM = nextIdx == 0 ? cfg.terminusRadiusM() : cfg.radiusM();
            if (cur.along() <= s.alongM() + leaveM) {
                break;
            }
            Passage p = departure(s, nextIdx, history, since, cfg);
            if (p != null) {   // null: we started tracking after this stop, its time is unknown
                fresh.add(p);
            }
            nextIdx++;
        }
        return new Detected(fresh, nextIdx);
    }
}
