package pl.kiedydojade.core.bus.tracking;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import pl.kiedydojade.domain.bus.Passage;
import pl.kiedydojade.domain.geo.Projection;
import pl.kiedydojade.domain.bus.Reading;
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
    private final TrackerSettings cfg;
    private Trip trip;
    private List<TrackPoint> history = new ArrayList<>();   // readings on the current trip
    private int nextIdx;                                    // first stop not passed yet
    private List<Passage> passages = new ArrayList<>();
    private final Set<String> finished = new HashSet<>();   // trip_ids this bus is done with
    private final java.util.Map<String, String> finishedWhy = new java.util.HashMap<>();   // trip_id -> why it was closed
    private Double previousTripDelay;
    private double maxAlong = Double.NEGATIVE_INFINITY;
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

    private boolean arrived() {
        return trip != null && nextIdx >= trip.stops().size();
    }

    public Status update(Reading r, Timetable tt) {
        newPassages = List.of();
        List<Trip> trips = tt.brigadeTrips(r.line(), r.brigade());
        if (trips.isEmpty()) {
            return unmatched("brygada " + r.brigade() + " nie ma kursów w rozkładzie (GTFS)");
        }
        if (trip != null && r.time().isAfter(trip.end().plus(Times.minutes(Math.max(cfg.postMin(), cfg.stickyPostMin()))))) {  // window ran out
            finish(trip, "minęło okno czasowe kursu");
        }

        // 1. candidates on route
        List<Trip> cands = Candidates.candidateTrips(trips, r, finished, cfg, trip);
        if (cands.isEmpty()) {
            return unmatched("brak kursu brygady " + r.brigade() + " około " + Times.hm(r.time()) + " (rozkład tej brygady: "
                    + span(trips) + "; " + around(trips, r.time()) + ")" + closedNow(trips, r.time()));
        }
        Double near = history.isEmpty() ? null : history.getLast().along();
        List<OnRoute> onRoute = new ArrayList<>();
        double nearest = Double.POSITIVE_INFINITY;
        for (Trip t : cands) {
            Projection p = Candidates.projectOnto(tt.shapes().get(t.shapeId()), r, t.equals(trip) ? near : null, cfg);
            nearest = Math.min(nearest, p.distM());
            if (p.distM() <= cfg.maxDistM()) {
                onRoute.add(new OnRoute(t, p));
            }
        }
        if (onRoute.isEmpty()) {
            return unmatched(String.format(java.util.Locale.ROOT, "poza trasą kursów brygady %s (najbliżej %.0f m)",
                    r.brigade(), nearest));
        }

        // 2. which trip
        Chosen chosen = choose(onRoute, r.time());
        if (chosen.pick() == null) {
            return unmatched(chosen.reason().isEmpty() ? "brak pasującego kursu" : chosen.reason());
        }
        Trip tr = chosen.pick().trip();
        Projection proj = chosen.pick().proj();

        // 3. stop passages
        history.add(new TrackPoint(r.time(), proj.alongM(), proj.distM()));
        if (history.size() > cfg.historyLen()) {
            history = new ArrayList<>(history.subList(history.size() - cfg.historyLen(), history.size()));
        }
        maxAlong = Math.max(maxAlong, proj.alongM());
        Instant since = passages.isEmpty() ? null : passages.getLast().actual();
        Passages.Detected d = Passages.detect(tr, history, nextIdx, since, cfg);
        passages.addAll(d.passages());
        newPassages = List.copyOf(d.passages());
        nextIdx = d.nextIdx();

        // 4. status
        Status status = StatusBuilder.build(tr, proj, history, maxAlong, passages, arrived(), previousTripDelay,
                r.time(), cfg);
        if (!chosen.reason().isEmpty() && status.reason().isEmpty()) {
            status = status.withReason(chosen.reason());
        }
        return status;
    }

    private void finish(Trip t, String why) {
        finished.add(t.tripId());
        finishedWhy.put(t.tripId(), why);
    }

    /** Trips running now that this bus had closed earlier: the usual reason a bus with a timetable stays unmatched. */
    private String closedNow(List<Trip> trips, Instant now) {
        StringBuilder sb = new StringBuilder();
        for (Trip t : trips) {
            if (finished.contains(t.tripId()) && !t.start().isAfter(now) && !t.end().isBefore(now)) {
                sb.append(sb.isEmpty() ? "; kurs " : ", ").append(Times.hm(t.start())).append('–').append(Times.hm(t.end()))
                        .append(" zamknięty (").append(finishedWhy.getOrDefault(t.tripId(), "?")).append(')');
            }
        }
        return sb.toString();
    }

    /** The brigade's trips in the loaded timetable as a range, e.g. {@code 2026-12-10 04:24–23:40}: shows at once if it is the wrong day. */
    private static String span(List<Trip> trips) {
        Trip first = trips.getFirst(), last = trips.getLast();
        for (Trip t : trips) {
            first = t.start().isBefore(first.start()) ? t : first;
            last = t.end().isAfter(last.end()) ? t : last;
        }
        String from = Times.local(first.start()).toLocalDate() + " " + Times.hm(first.start());
        String to = Times.local(last.end()).toLocalDate().equals(Times.local(first.start()).toLocalDate()) ? Times.hm(last.end())
                : Times.local(last.end()).toLocalDate() + " " + Times.hm(last.end());
        return trips.size() + " kursów, " + from + "–" + to;
    }

    /** The trips either side of the reading: tells a long layover or break (nothing to match) from a missing timetable. */
    private static String around(List<Trip> trips, Instant now) {
        Trip before = null, after = null;
        for (Trip t : trips) {
            if (!t.end().isAfter(now) && (before == null || t.end().isAfter(before.end()))) {
                before = t;
            }
            if (t.start().isAfter(now) && (after == null || t.start().isBefore(after.start()))) {
                after = t;
            }
        }
        String prev = before == null ? "wcześniej brak kursów" : "poprzedni kurs do " + hmOn(before.end(), now);
        String next = after == null ? "dalej brak kursów" : "następny od " + hmOn(after.start(), now);
        return prev + ", " + next;
    }

    /** HH:mm, with the date added when it is not the reading's own day. */
    private static String hmOn(Instant t, Instant ref) {
        return Times.local(t).toLocalDate().equals(Times.local(ref).toLocalDate()) ? Times.hm(t)
                : Times.local(t).toLocalDate() + " " + Times.hm(t);
    }

    private record Chosen(OnRoute pick, String reason) {}

    private Chosen choose(List<OnRoute> onRoute, Instant now) {
        String reason = "";
        if (trip != null) {
            Assessment a = TripChoice.assessCurrent(trip, onRoute, arrived(), history, now, cfg);
            if (a.verdict() == Verdict.KEEP) {
                return new Chosen(a.current(), "");
            }
            Trip current = trip;
            List<OnRoute> others = onRoute.stream().filter(o -> !o.trip().equals(current)).toList();
            if (a.verdict() == Verdict.WRONG_DIRECTION && others.isEmpty()) {
                // moving back with no other trip to switch to (GPS jitter, a turn-around): stay on this trip
                // rather than closing it, or the bus would stay unmatched until the app restarts
                return new Chosen(a.current(), "");
            }
            if (a.verdict() == Verdict.HANDOVER) {
                finish(trip, "autobus dojechał do końca i jest następny kurs");
            }
            if (a.verdict() == Verdict.WRONG_DIRECTION) {
                finish(trip, "pojazd cofnął się na trasie");
                reason = "pojazd cofnął się na trasie poprzedniego kursu, zmieniono kurs";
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

    private void setTrip(Trip next) {
        if (trip != null && !trip.equals(next) && !passages.isEmpty()) {
            previousTripDelay = passages.getLast().delayMin();
        }
        trip = next;
        history = new ArrayList<>();
        nextIdx = 0;
        passages = new ArrayList<>();
        maxAlong = Double.NEGATIVE_INFINITY;
    }

    private Status unmatched(String reason) {
        setTrip(null);
        return Status.unmatched(reason);
    }
}
