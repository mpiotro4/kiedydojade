package pl.kiedydojade.core.bus.tracking;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import pl.kiedydojade.domain.bus.FilterSettings;
import pl.kiedydojade.domain.enums.FilterVerdict;
import pl.kiedydojade.domain.enums.MatchStatus;
import pl.kiedydojade.domain.bus.PollRecord;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.bus.Passage;
import pl.kiedydojade.domain.bus.Poll;
import pl.kiedydojade.domain.bus.SignalGap;
import pl.kiedydojade.domain.bus.Status;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.domain.timetable.TripSchedule;
import pl.kiedydojade.domain.bus.VehicleView;
import pl.kiedydojade.core.bus.port.ObservationStore;
import pl.kiedydojade.core.bus.port.PositionSource;
import pl.kiedydojade.core.timetable.port.TimetableSource;

/**
 * The live state of the day: one poll at a time (fetch, process, store), the timetable swapped when the service
 * day changes (vehicle trackers survive midnight), and what the web pages read. A poll is called from one
 * thread (the scheduler), reads come from request threads.
 */
public final class LiveTracking {
    /** A daily window (local time) in which positions are collected. */
    public record Window(LocalTime from, LocalTime to) {}

    /**
     * Everything the live page needs, copied under the lock. {@code lostSince}: the vehicles that went silent on their
     * way, with the time of their last reading.
     */
    public record State(Map<String, VehicleView> views, Map<String, Instant> lostSince, Map<String, Polyline> shapes, Timetable timetable,
                        Instant lastPoll, String lastError) {}

    /**
     * The trip a vehicle is on and the stops it has passed. {@code lostSince}: its last reading, when it is silent now
     * (else null); {@code gaps}: the times it was silent earlier on this trip.
     */
    public record TripProgress(Trip trip, List<Passage> passages, Map<String, Polyline> shapes, Instant lostSince,
                               List<SignalGap> gaps) {
        /** The trip as the forecast reads it: its timetable with the passages measured so far. */
        public TripSchedule schedule() {
            Map<Integer, Passage> passed = new java.util.LinkedHashMap<>();
            passages.forEach(x -> passed.put(x.index(), x));
            List<TripSchedule.Stop> stops = new java.util.ArrayList<>();
            for (int i = 0; i < trip.stops().size(); i++) {
                StopTime s = trip.stops().get(i);
                Passage x = passed.get(i);
                stops.add(new TripSchedule.Stop(s.seq(), s.stopId(), s.name(), s.requestStop(), s.lat(), s.lon(),
                        s.dep(), x != null ? x.actual() : null,
                        x != null ? x.method().name().toLowerCase(java.util.Locale.ROOT) : null,
                        x != null ? x.delayMin() : null));
            }
            return new TripSchedule(trip.tripId(), trip.line(), trip.headsign(), trip.directionId(), trip.brigade(),
                    stops);
        }
    }

    private final TimetableSource timetables;
    private final PositionSource positions;
    private final ObservationStore store;
    private final Clock clock;
    private final List<Window> hours;
    private final TrackerSettings trackerCfg;
    private final FilterSettings filterCfg;

    private final Object lock = new Object();
    private Processor processor;
    private LocalDate day;
    private Instant lastPoll;
    private String lastError;
    private final Deque<PollRecord> recentPolls = new ArrayDeque<>();   // newest first
    private int failuresInARow;
    private Instant lastSuccess;
    private Instant timetableLoadedAt;
    private final Instant startedAt;
    private Instant lastNewReading;      // the last poll that brought a reading not seen before and not too old

    private static final int KEPT_POLLS = 200;

    public LiveTracking(TimetableSource timetables, PositionSource positions, ObservationStore store, Clock clock,
                        List<Window> hours, FilterSettings filterCfg, TrackerSettings trackerCfg) {
        this.timetables = timetables;
        this.positions = positions;
        this.store = store;
        this.clock = clock;
        this.hours = hours;
        this.filterCfg = filterCfg;
        this.trackerCfg = trackerCfg;
        this.startedAt = clock.instant();
    }

    /**
     * One round: load the day's timetable if needed, and inside the collection hours fetch, process and store.
     * Returns how many readings were stored, or -1 when outside the collection hours (nothing fetched).
     */
    public int pollOnce() {
        Instant now = clock.instant();
        ensureTimetable(now);
        if (!collectingNow(now)) {
            return -1;
        }
        long t0 = System.nanoTime();
        Poll poll = positions.fetch();
        List<Observation> observations;
        synchronized (lock) {
            observations = processor.process(poll);
        }
        store.save(observations);
        synchronized (lock) {
            lastPoll = poll.time();
            lastError = null;
            lastSuccess = now;
            failuresInARow = 0;
            if (observations.stream().anyMatch(o -> o.filter() != FilterVerdict.STALE)) {
                lastNewReading = now;
            }
            remember(summary(poll, observations, now, (System.nanoTime() - t0) / 1_000_000));
        }
        return observations.size();
    }

    /** Remembers why the last poll failed (shown on the page). */
    public void recordError(String message) {
        synchronized (lock) {
            Instant now = clock.instant();
            lastError = Times.hms(now) + " " + message;
            failuresInARow++;
            remember(PollRecord.failed(now, message));
        }
    }

    private void remember(PollRecord r) {
        recentPolls.addFirst(r);
        if (recentPolls.size() > KEPT_POLLS) {
            recentPolls.removeLast();
        }
    }

    private static PollRecord summary(Poll poll, List<Observation> obs, Instant at, long ms) {
        int stale = 0, jumps = 0, matched = 0, unmatched = 0;
        for (Observation o : obs) {
            if (o.filter() == FilterVerdict.STALE) {
                stale++;
            } else if (o.filter() == FilterVerdict.GPS_JUMP) {
                jumps++;
            } else if (o.status() != null) {
                if (o.status().status() == MatchStatus.UNMATCHED) {
                    unmatched++;
                } else {
                    matched++;
                }
            }
        }
        int fetched = poll.readings().size();
        return new PollRecord(at, true, fetched, obs.size(), fetched - obs.size(), stale, jumps, matched, unmatched,
                poll.rt().size(), ms, null);
    }

    /** Whether the loaded timetable has trips of today's service day (a stale feed has only earlier days). */
    public boolean hasTimetableForToday() {
        LocalDate today = Times.local(clock.instant()).toLocalDate();
        synchronized (lock) {
            return processor != null && processor.timetable().trips().stream().anyMatch(t -> t.serviceDate().equals(today));
        }
    }

    /**
     * Whether new readings are still coming in: false once none has been stored for longer than {@code maxSilence}
     * (the API fails or repeats old positions, the database refuses writes, the timetable does not load). The
     * silence is counted from the start of the application or of today's collection window at the earliest, and
     * outside the collection hours none is expected.
     */
    public boolean receivingData(Duration maxSilence) {
        Instant now = clock.instant();
        Instant since = startedAt;
        if (!hours.isEmpty()) {
            var local = Times.local(now);
            LocalTime t = local.toLocalTime();
            Window window = hours.stream().filter(w -> !t.isBefore(w.from()) && !t.isAfter(w.to())).findFirst()
                    .orElse(null);
            if (window == null) {
                return true;
            }
            Instant opened = local.with(window.from()).toInstant();
            since = opened.isAfter(since) ? opened : since;
        }
        synchronized (lock) {
            if (lastNewReading != null && lastNewReading.isAfter(since)) {
                since = lastNewReading;
            }
        }
        return Duration.between(since, now).compareTo(maxSilence) <= 0;
    }

    /** How the polling has been going, for the diagnostics page. */
    public record PollHealth(List<PollRecord> recent, int failuresInARow, Instant lastSuccess, LocalDate timetableDay,
                             Instant timetableLoadedAt, int timetableTrips, List<LocalDate> timetableDates) {}

    public PollHealth health() {
        synchronized (lock) {
            return new PollHealth(List.copyOf(recentPolls), failuresInARow, lastSuccess, day, timetableLoadedAt,
                    processor == null ? 0 : processor.timetable().trips().size(),
                    processor == null ? List.of() : processor.timetable().trips().stream().map(Trip::serviceDate).distinct()
                            .sorted().toList());
        }
    }

    /** When the timetable in use was loaded; null before the first one. */
    public Instant timetableLoadedAt() {
        synchronized (lock) {
            return timetableLoadedAt;
        }
    }

    private void ensureTimetable(Instant now) {
        LocalDate d = Times.local(now).toLocalDate();
        synchronized (lock) {
            if (d.equals(day)) {
                return;
            }
        }
        install(timetables.forDay(d), d);        // slow load happens outside the lock
    }

    /**
     * Re-reads today's timetable from the source, e.g. after the GTFS files were replaced. If loading fails the
     * current timetable stays in use and the exception is passed on.
     */
    public void reloadTimetable() {
        LocalDate d = Times.local(clock.instant()).toLocalDate();
        install(timetables.forDay(d), d);
    }

    private void install(Timetable tt, LocalDate d) {
        synchronized (lock) {
            if (processor == null) {
                processor = new Processor(tt, trackerCfg, new ReadingFilter(filterCfg));
            } else {                              // keep trackers across midnight, swap the timetable
                processor.setTimetable(tt);
            }
            day = d;
            timetableLoadedAt = clock.instant();
        }
    }

    private boolean collectingNow(Instant now) {
        if (hours.isEmpty()) {
            return true;
        }
        LocalTime t = Times.local(now).toLocalTime();
        return hours.stream().anyMatch(w -> !t.isBefore(w.from()) && !t.isAfter(w.to()));
    }

    // ---------------------------------------------------------------- read side

    public State state() {
        synchronized (lock) {
            if (processor == null) {
                return new State(Map.of(), Map.of(), Map.of(), null, lastPoll, lastError);
            }
            Map<String, VehicleView> views = processor.views();
            Map<String, Instant> lost = new HashMap<>();
            views.forEach((id, v) -> {
                Instant since = lostSince(v);
                if (since != null) {
                    lost.put(id, since);
                }
            });
            return new State(views, lost, processor.timetable().shapes(), processor.timetable(), lastPoll,
                    lastError);
        }
    }

    /**
     * The last reading of a bus that went silent between its first and last stop; null for one that is heard or is
     * not on its way. Measured against the last poll, not the clock: when the city API fails, the buses are not to blame.
     */
    private Instant lostSince(VehicleView v) {
        Status st = v.status();
        if (lastPoll == null || st.trip() == null || st.lastPassage() == null || st.alongM() == null
                || st.alongM() >= st.trip().stops().getLast().alongM() - trackerCfg.terminusRadiusM()) {
            return null;
        }
        Instant last = v.reading().time();
        return Times.seconds(last, lastPoll) > trackerCfg.signalLostS() ? last : null;
    }

    private TripProgress progressOf(String vehicle, VehicleTracker tr) {
        VehicleView v = processor.view(vehicle);
        return new TripProgress(tr.trip(), tr.passages(), processor.timetable().shapes(),
                v == null ? null : lostSince(v), tr.gaps());
    }

    /** Every vehicle that is on a trip now, with the stops it has passed. */
    public List<TripProgress> activeTrips() {
        synchronized (lock) {
            if (processor == null) {
                return List.of();
            }
            return processor.trackers().entrySet().stream().filter(e -> e.getValue().trip() != null)
                    .map(e -> progressOf(e.getKey(), e.getValue())).toList();
        }
    }

    public Optional<TripProgress> progress(String vehicle) {
        synchronized (lock) {
            if (processor == null) {
                return Optional.empty();
            }
            VehicleTracker tr = processor.trackers().get(vehicle);
            if (tr == null || tr.trip() == null) {
                return Optional.empty();
            }
            return Optional.of(progressOf(vehicle, tr));
        }
    }
}
