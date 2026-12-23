package pl.kiedydojade.core.bus.tracking;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import pl.kiedydojade.domain.enums.FilterVerdict;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.bus.Passage;
import pl.kiedydojade.domain.bus.Poll;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.bus.Status;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.bus.VehicleView;

/**
 * The processing pipeline: filter, match to a trip, find stop passages, produce observations. No network,
 * files or storage here: the caller feeds polls in and decides what to do with the observations.
 */
public final class Processor {
    /** Bump when the matching logic changes in a way that can change results; stored with every observation. */
    public static final int MATCHER_VERSION = 5;   // 2: the trip a bus is on stays matched up to sticky-post-min after its end; 3: moving back on the only trip no longer closes it; 4: no arrival at the end of a trip not started, no stops over position jumps, being early weighs more than being late; 5: a street the route uses twice, a trip left for moving back can be taken again

    private Timetable timetable;
    private final TrackerSettings trackerCfg;
    private final ReadingFilter filter;
    private final Map<String, VehicleTracker> trackers = new HashMap<>();
    private final Map<String, VehicleView> views = new HashMap<>();

    public Processor(Timetable timetable, TrackerSettings trackerCfg, ReadingFilter filter) {
        this.timetable = timetable;
        this.trackerCfg = trackerCfg;
        this.filter = filter;
    }

    public List<Observation> process(Poll poll) {
        List<Observation> out = new ArrayList<>();
        for (Reading r : poll.readings()) {
            FilterVerdict verdict = filter.check(r, poll.time());
            if (verdict == FilterVerdict.DUPLICATE) {
                continue;
            }
            Status st = null;
            List<Passage> passages = List.of();
            if (verdict == FilterVerdict.OK) {
                VehicleTracker tr = trackers.computeIfAbsent(r.vehicle(), v -> new VehicleTracker(trackerCfg));
                st = tr.update(r, timetable);
                passages = tr.newPassages();
                views.put(r.vehicle(), new VehicleView(r, st, poll.rt().get(r.vehicle()), poll.time()));
            }
            out.add(new Observation(poll.time(), r, verdict, st, poll.rt().get(r.vehicle()), MATCHER_VERSION, passages));
        }
        return out;
    }

    public Timetable timetable() {
        return timetable;
    }

    /** Swaps the timetable (new service day); trackers and filter state are kept. */
    public void setTimetable(Timetable timetable) {
        this.timetable = timetable;
    }

    public Map<String, VehicleView> views() {
        return Map.copyOf(views);
    }

    /** The vehicle's latest state, or null. */
    public VehicleView view(String vehicle) {
        return views.get(vehicle);
    }

    public Map<String, VehicleTracker> trackers() {
        return trackers;
    }
}
