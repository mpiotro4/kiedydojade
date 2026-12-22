package pl.kiedydojade.core.bus.tracking;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import pl.kiedydojade.domain.bus.Note;
import pl.kiedydojade.domain.bus.Passage;
import pl.kiedydojade.domain.enums.Message;
import pl.kiedydojade.domain.geo.Projection;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.bus.SignalGap;
import pl.kiedydojade.domain.bus.Status;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.geo.TrackPoint;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.core.bus.tracking.TripChoice.Assessment;
import pl.kiedydojade.core.bus.tracking.TripChoice.OnRoute;
import pl.kiedydojade.core.bus.tracking.TripChoice.Verdict;

/**
 * Per-vehicle state: which trip it runs, which stops it passed, how late it is. One reading goes through four
 * steps: candidates (brigade's trips whose window covers the reading, projected onto their routes), trip
 * choice (keep the current trip or pick a new one), passages (stops now passed, with times) and status
 * (confirmed / tentative, delay, note). This class holds the state between readings and runs them in order.
 */
public final class VehicleTracker {
    private static final double JUMP_SLACK_M = 300;         // GPS noise and uneven reporting
    private final TrackerSettings cfg;
    private Trip trip;
    private List<TrackPoint> history = new ArrayList<>();   // readings on the current trip
    private int nextIdx;                                    // first stop not passed yet
    private List<Passage> passages = new ArrayList<>();
    private final Set<String> finished = new HashSet<>();   // trip_ids this bus is done with
    private final java.util.Map<String, Note> finishedWhy = new java.util.HashMap<>();   // trip_id -> why it was closed
    private final java.util.Map<String, Instant> setAside = new java.util.HashMap<>();   // trip_id -> not considered until: left for moving back
    private Double previousTripDelay;
    private double maxAlong = Double.NEGATIVE_INFINITY;
    private Instant lastReading;                            // on the current trip, position glitches included
    private List<SignalGap> gaps = new ArrayList<>();       // times without readings on the current trip
    private List<Passage> newPassages = List.of();          // found by the latest update()

    public VehicleTracker(TrackerSettings cfg) {
        this.cfg = cfg;
    }

    /** The trip being tracked, or null. */
    public Trip trip() {
        return trip;
    }

    public List<Passage> passages() {
        return List.copyOf(passages);
    }

    /** Stops the latest {@link #update} showed as newly passed; empty if it found none or did not match. */
    public List<Passage> newPassages() {
        return newPassages;
    }

    /** When the bus sent nothing for longer than {@code signalLostS} while driving the current trip. */
    public List<SignalGap> gaps() {
        return List.copyOf(gaps);
    }

    private boolean arrived() {
        return trip != null && nextIdx >= trip.stops().size();
    }

    public Status update(Reading r, Timetable tt) {
        newPassages = List.of();
        List<Trip> trips = tt.brigadeTrips(r.line(), r.brigade());
        if (trips.isEmpty()) {
            return unmatched(Note.of(Message.NO_BRIGADE_TRIPS, r.brigade()));
        }
        if (trip != null && r.time().isAfter(trip.end().plus(Times.minutes(Math.max(cfg.postMin(), cfg.stickyPostMin()))))) {  // window ran out
            finish(trip, Note.of(Message.TRIP_WINDOW_PASSED));
        }

        // 1. candidates on route
        List<Trip> cands = Candidates.candidateTrips(trips, r, closed(r.time()), cfg, trip);
        if (cands.isEmpty()) {
            return unmatched(Note.of(Message.NO_TRIP_AROUND, r.brigade(), Times.hm(r.time()), span(trips),
                    around(trips, r.time()), closedNow(trips, r.time())));
        }
        Double near = history.isEmpty() ? null : history.getLast().along();
        List<OnRoute> onRoute = new ArrayList<>();
        double nearest = Double.POSITIVE_INFINITY;
        for (Trip t : cands) {
            var shape = tt.shapes().get(t.shapeId());
            Projection p = near != null && t.equals(trip)
                    ? Candidates.projectCurrent(t, shape, r, near, reachableM(r.time()), cfg)
                    : Candidates.projectFresh(t, shape, r, cfg);
            nearest = Math.min(nearest, p.distM());
            // a trip it has passed stops on is kept: implausible positions on it are dealt with below. One it only
            // waited for (or drove by the start of) is not: leaving far ahead of its time, the bus runs something else
            boolean running = t.equals(trip) && !passages.isEmpty();
            if (p.distM() <= cfg.maxDistM() && (running || !TripChoice.tooEarly(t, p.alongM(), r.time(), cfg))) {
                onRoute.add(new OnRoute(t, p));
            }
        }
        if (onRoute.isEmpty()) {
            return unmatched(nearest <= cfg.maxDistM() ? Note.of(Message.NO_MATCHING_TRIP)
                    : Note.of(Message.OFF_ROUTE, r.brigade(), nearest));
        }

        // 2. which trip
        Chosen chosen = choose(onRoute, r.time());
        if (chosen.pick() == null) {
            return unmatched(chosen.reason().isEmpty() ? Note.of(Message.NO_MATCHING_TRIP) : chosen.reason());
        }
        Trip tr = chosen.pick().trip();
        Projection proj = chosen.pick().proj();

        noteGap(r.time());

        // 3. stop passages
        if (implausibleJump(proj.alongM(), r.time())) {   // keep what is known: no stops are made up over the gap
            TrackPoint last = history.getLast();
            return StatusBuilder.build(tr, new Projection(last.dist(), last.along()), history, maxAlong, passages,
                    arrived(), previousTripDelay, r.time(), cfg);
        }
        history.add(new TrackPoint(r.time(), proj.alongM(), proj.distM()));
        if (history.size() > cfg.historyLen()) {
            history = new ArrayList<>(history.subList(history.size() - cfg.historyLen(), history.size()));
        }
        maxAlong = Math.max(maxAlong, proj.alongM());
        Instant since = passages.isEmpty() ? null : passages.getLast().actual();
        // until a stop has a time, nothing is settled: a bus that drove to the start along the route starts over
        Passages.Detected d = Passages.detect(tr, history, passages.isEmpty() ? 0 : nextIdx, since, cfg);
        passages.addAll(d.passages());
        newPassages = List.copyOf(d.passages());
        nextIdx = d.nextIdx();
        if (arrived() && !setAside.isEmpty()) {   // it completed this trip: earlier ones it had left are over
            for (Trip t : trips) {
                if (setAside.containsKey(t.tripId()) && t.start().isBefore(tr.start())) {
                    finish(t, Note.of(Message.MOVED_BACK));
                    setAside.remove(t.tripId());
                }
            }
        }

        // 4. status
        Status status = StatusBuilder.build(tr, proj, history, maxAlong, passages, arrived(), previousTripDelay,
                r.time(), cfg);
        if (!chosen.reason().isEmpty() && status.reason().isEmpty()) {
            status = status.withReason(chosen.reason());
        }
        return status;
    }

    /** Only between its first and last stop: a bus waiting at a terminus with its equipment off has lost nothing. */
    private void noteGap(Instant now) {
        if (lastReading != null && !passages.isEmpty() && !arrived()
                && Times.seconds(lastReading, now) > cfg.signalLostS()) {
            gaps.add(new SignalGap(lastReading, now));
        }
        lastReading = now;
    }

    /** Further along the route than the bus can have driven since its last reading on this trip. */
    private boolean implausibleJump(double along, Instant now) {
        if (history.isEmpty()) {
            return false;
        }
        return along - history.getLast().along() > reachableM(now);
    }

    private double reachableM(Instant now) {
        return cfg.maxProgressKmh() / 3.6 * Times.seconds(history.getLast().t(), now) + JUMP_SLACK_M;
    }

    /** Trips not to consider: done with, or left a moment ago for moving back along them. */
    private Set<String> closed(Instant now) {
        if (setAside.isEmpty()) {
            return finished;
        }
        Set<String> all = new HashSet<>(finished);
        setAside.forEach((id, until) -> {
            if (until.isAfter(now)) {
                all.add(id);
            }
        });
        return all;
    }

    private void finish(Trip t, Note why) {
        finished.add(t.tripId());
        finishedWhy.put(t.tripId(), why);
    }

    /** Trips running now that this bus had closed earlier: the usual reason a bus with a timetable stays unmatched. */
    private List<Note> closedNow(List<Trip> trips, Instant now) {
        List<Note> closed = new ArrayList<>();
        Set<String> ids = closed(now);
        for (Trip t : trips) {
            if (ids.contains(t.tripId()) && !t.start().isAfter(now) && !t.end().isBefore(now)) {
                closed.add(Note.of(Message.TRIP_CLOSED, Times.hm(t.start()), Times.hm(t.end()), finishedWhy.getOrDefault(t.tripId(), Note.NONE)));
            }
        }
        return closed;
    }

    /** The brigade's trips in the loaded timetable as a range, e.g. {@code 2026-12-10 04:24–23:40}: shows at once if it is the wrong day. */
    private static Note span(List<Trip> trips) {
        Trip first = trips.getFirst(), last = trips.getLast();
        for (Trip t : trips) {
            first = t.start().isBefore(first.start()) ? t : first;
            last = t.end().isAfter(last.end()) ? t : last;
        }
        String from = Times.local(first.start()).toLocalDate() + " " + Times.hm(first.start());
        String to = Times.local(last.end()).toLocalDate().equals(Times.local(first.start()).toLocalDate()) ? Times.hm(last.end())
                : Times.local(last.end()).toLocalDate() + " " + Times.hm(last.end());
        return Note.of(Message.TRIPS_SPAN, trips.size(), from, to);
    }

    /** The trips either side of the reading: tells a long layover or break (nothing to match) from a missing timetable. */
    private static Note around(List<Trip> trips, Instant now) {
        Trip before = null, after = null;
        for (Trip t : trips) {
            if (!t.end().isAfter(now) && (before == null || t.end().isAfter(before.end()))) {
                before = t;
            }
            if (t.start().isAfter(now) && (after == null || t.start().isBefore(after.start()))) {
                after = t;
            }
        }
        Note prev = before == null ? Note.of(Message.NO_EARLIER_TRIPS) : Note.of(Message.PREVIOUS_TRIP, hmOn(before.end(), now));
        Note next = after == null ? Note.of(Message.NO_LATER_TRIPS) : Note.of(Message.NEXT_TRIP, hmOn(after.start(), now));
        return Note.of(Message.BEFORE_AND_AFTER, prev, next);
    }

    /** HH:mm, with the date added when it is not the reading's own day. */
    private static String hmOn(Instant t, Instant ref) {
        return Times.local(t).toLocalDate().equals(Times.local(ref).toLocalDate()) ? Times.hm(t)
                : Times.local(t).toLocalDate() + " " + Times.hm(t);
    }

    private record Chosen(OnRoute pick, Note reason) {}

    private Chosen choose(List<OnRoute> onRoute, Instant now) {
        Note reason = Note.NONE;
        if (trip != null) {
            Assessment a = TripChoice.assessCurrent(trip, onRoute, arrived(), history, now, cfg);
            if (a.verdict() == Verdict.KEEP) {
                if (waitingAtStart()) {
                    // not departed yet: the choice is not binding. A bus that waits at its first stop through a
                    // long break (or whose trip was run by another vehicle) moves on to the trip that now fits
                    // its schedule best, instead of departing an hour "late" on the one it was first given.
                    OnRoute best = TripChoice.pickFresh(onRoute, now, cfg);
                    if (!best.trip().equals(trip)) {
                        setTrip(best.trip());
                        return new Chosen(best, Note.NONE);
                    }
                }
                return new Chosen(a.current(), Note.NONE);
            }
            Trip current = trip;
            List<OnRoute> others = onRoute.stream().filter(o -> !o.trip().equals(current)).toList();
            if (a.verdict() == Verdict.WRONG_DIRECTION && others.isEmpty()) {
                // moving back with no other trip to switch to (GPS jitter, a turn-around): stay on this trip
                // rather than closing it, or the bus would stay unmatched until the app restarts
                return new Chosen(a.current(), Note.NONE);
            }
            if (a.verdict() == Verdict.HANDOVER) {
                finish(trip, Note.of(Message.TRIP_HANDOVER));
            }
            if (a.verdict() == Verdict.WRONG_DIRECTION) {
                if (!passages.isEmpty()) {   // never driven (a run to the start along its route): it is still to come
                    // not for good: a wrong guess here must not keep the bus off its own trip for the rest of the ride
                    setAside.put(trip.tripId(), now.plusMillis(Math.round(cfg.backwardsWindowS() * 1000)));
                    finishedWhy.put(trip.tripId(), Note.of(Message.MOVED_BACK));
                }
                reason = Note.of(Message.MOVED_BACK_SWITCHED);
            }
            onRoute = others;
            if (onRoute.isEmpty()) {
                return new Chosen(null, reason);
            }
        }
        OnRoute pick = TripChoice.pickFresh(onRoute, now, cfg);
        setTrip(pick.trip());
        return new Chosen(pick, reason);
    }

    /** On a trip, no stop passed and never beyond the starting terminus area. */
    private boolean waitingAtStart() {
        return trip != null && nextIdx == 0 && passages.isEmpty() && !history.isEmpty()
                && !TripChoice.leftStart(trip, maxAlong, cfg);
    }

    private void setTrip(Trip next) {
        if (trip != null && !trip.equals(next) && !passages.isEmpty()) {
            previousTripDelay = passages.getLast().delayMin();
        }
        trip = next;
        history = new ArrayList<>();
        nextIdx = 0;
        passages = new ArrayList<>();
        maxAlong = Double.NEGATIVE_INFINITY;
        lastReading = null;
        gaps = new ArrayList<>();
    }

    private Status unmatched(Note reason) {
        setTrip(null);
        return Status.unmatched(reason);
    }
}
