package pl.kiedydojade.domain.tracking;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import pl.kiedydojade.domain.model.FilterVerdict;
import pl.kiedydojade.domain.model.Observation;
import pl.kiedydojade.domain.model.Passage;
import pl.kiedydojade.domain.model.Status;
import pl.kiedydojade.domain.model.StoredPosition;
import pl.kiedydojade.domain.model.Timetable;
import pl.kiedydojade.domain.model.TrackerSettings;

/**
 * Matches the stored readings of a finished day again with the current logic. Every vehicle goes through a
 * fresh tracker in time order (the tracker has state), but only rows that had no trip are meant to change:
 * rows that were matched stay as they were.
 */
public final class Backfill {
    /**
     * @param rematched    rows that were unmatched and now have a trip
     * @param rtCompared   new matches on rows where GTFS-RT also named a trip; {@code rtAgree} of them name the same one
     * @param withPassages other rows (already matched) on which a stop passage was found: they may fill in stops
     *                     that were never measured
     */
    public record Result(int replayed, int wereUnmatched, List<Observation> rematched, List<Observation> withPassages,
                         int rtCompared, int rtAgree) {
        public int stillUnmatched() {
            return wereUnmatched - rematched.size();
        }
    }

    private final TrackerSettings cfg;

    public Backfill(TrackerSettings cfg) {
        this.cfg = cfg;
    }

    /** {@code positions} must be ordered by time. */
    public Result replay(List<StoredPosition> positions, Timetable timetable) {
        Map<String, VehicleTracker> trackers = new HashMap<>();
        List<Observation> rematched = new ArrayList<>();
        List<Observation> withPassages = new ArrayList<>();
        int wereUnmatched = 0, rtCompared = 0, rtAgree = 0;
        for (StoredPosition sp : positions) {
            var r = sp.reading();
            VehicleTracker tracker = trackers.computeIfAbsent(r.vehicle(), v -> new VehicleTracker(cfg));
            Status st = tracker.update(r, timetable);
            List<Passage> passages = tracker.newPassages();
            boolean was = sp.ourTripId() == null;
            if (was) {
                wereUnmatched++;
            }
            if (st.trip() == null) {
                continue;
            }
            var o = new Observation(r.time(), r, FilterVerdict.OK, st, null, Processor.MATCHER_VERSION, passages);
            if (was) {
                rematched.add(o);
                if (sp.rtTripId() != null) {
                    rtCompared++;
                    rtAgree += sp.rtTripId().equals(o.ourTripId()) ? 1 : 0;
                }
            } else if (!passages.isEmpty()) {
                withPassages.add(o);
            }
        }
        return new Result(positions.size(), wereUnmatched, rematched, withPassages, rtCompared, rtAgree);
    }
}
