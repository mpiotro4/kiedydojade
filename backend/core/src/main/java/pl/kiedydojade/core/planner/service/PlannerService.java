package pl.kiedydojade.core.planner.service;

import java.text.Collator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.core.planner.network.TransitNetwork;
import pl.kiedydojade.core.planner.network.TransitNetwork.Pattern;
import pl.kiedydojade.core.planner.network.TransitNetwork.Place;
import pl.kiedydojade.core.planner.network.TransitNetwork.Stop;
import pl.kiedydojade.core.planner.network.TransitNetwork.Trip;
import pl.kiedydojade.core.planner.network.TransitNetwork.Walk;
import pl.kiedydojade.core.planner.port.NetworkSource;
import pl.kiedydojade.core.planner.port.RideHistory;
import pl.kiedydojade.core.planner.routing.Choice;
import pl.kiedydojade.core.planner.routing.Itinerary;
import pl.kiedydojade.core.planner.routing.LiveTimes;
import pl.kiedydojade.core.planner.routing.Raptor;
import pl.kiedydojade.domain.bus.VehicleView;
import pl.kiedydojade.domain.enums.Precision;
import pl.kiedydojade.domain.enums.TimeFormat;
import pl.kiedydojade.domain.enums.TransportMode;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.timetable.StopNames;
import pl.kiedydojade.domain.timetable.TripSchedule;

/**
 * The trip planner: the ways from one place to another by bus, tram and metro, with up to three changes.
 *
 * <p>The search runs in memory on the timetable of the coming days ({@link TransitNetwork}). For the near future it goes
 * by expected times instead of the timetable's: every vehicle on a trip now is forecast from its position, and a trip a
 * connection wants to use that has not set off yet is forecast from the running times on its way; the search is then
 * repeated, so that a change the forecast breaks is not offered. The metro sends no positions and has no timetable, only
 * how often it runs.
 */
@Service
public class PlannerService {
    /** How many connections the page lists. */
    static final int SHOWN = 5;
    /** The searches behind one answer, each setting off just after the earliest connection of the one before. */
    private static final int SEARCHES = 8;
    /** How many times one search is repeated with newly forecast trips. */
    private static final int REPEATS = 4;
    /** One more change must save at least this much. */
    private static final int CHANGE_COST_S = 180;
    /** The next connection may be this far off (the last metro to the first bus). */
    private static final int HORIZON_S = 6 * 3600;
    /** Expected times are recomputed at most this often, for everyone at once. */
    private static final Duration LIVE_KEPT = Duration.ofSeconds(20);
    /** Traffic now says something about the rest of the day, and at night about these next hours. */
    private static final Duration FORECAST_AHEAD = Duration.ofHours(3);
    private static final Duration NOW_TOLERANCE = Duration.ofMinutes(2);
    /** A trip due to have set off this long ago without a position is "unseen". */
    private static final int UNSEEN_AFTER_S = 120;
    /** A change with less time to spare than this, which the ride before could use up, is "tight". */
    private static final int TIGHT_S = 120;
    /** No poll for this long: the positions are not coming in. */
    private static final Duration POSITIONS_STALE = Duration.ofMinutes(3);
    private static final Duration LOAD_RETRY = Duration.ofMinutes(30);
    private static final int ANSWERS_KEPT = 64;
    static final int HISTORY_DAYS = 7;

    private final NetworkSource source;
    private final LiveTracking tracking;
    private final Forecaster forecaster;
    private final RideHistory history;
    private final Clock clock;
    private final int daysAhead;

    private volatile Loaded loaded;
    private Instant lastAttempt;
    private final Object liveLock = new Object();
    private Live live;
    private final Map<Question, PlanJson.Plan> answers = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Question, PlanJson.Plan> eldest) {
            return size() > ANSWERS_KEPT;
        }
    };

    private record Loaded(TransitNetwork network, PlanJson.Places places, Instant at) {}

    private record Question(String from, String to, Instant at, Choice choice, Instant asOf) {}

    /** What is known of a vehicle on a trip. {@code lost}: it has stopped sending positions. */
    private record Seen(double lat, double lon, Instant time, String lastStop, Double delayMin, boolean lost) {}

    /** The traffic at one moment. {@code seen}: by {@link #key}. */
    private record Live(TransitNetwork network, LiveTimes times, Map<Long, Seen> seen, boolean positions) {}

    public PlannerService(NetworkSource source, LiveTracking tracking, Forecaster forecaster, RideHistory history,
                          KiedyProperties props, Clock clock) {
        this.source = source;
        this.tracking = tracking;
        this.forecaster = forecaster;
        this.history = history;
        this.clock = clock;
        this.daysAhead = Math.max(1, props.timetableDaysAhead());
    }

    // ---------------------------------------------------------------- the timetable

    /**
     * Loads the timetable if there is none yet, or if the live map has since taken up a newer one (after midnight and
     * after the nightly feed). Reads the whole feed, so it is called by a job, never by a request; meanwhile the previous
     * timetable stays in use. Returns whether it loaded one.
     */
    public synchronized boolean refreshTimetable() {
        Instant now = clock.instant();
        Instant wanted = tracking.timetableLoadedAt();
        Loaded current = loaded;
        if (wanted == null || current != null && !current.at().isBefore(wanted)
                || lastAttempt != null && !lastAttempt.isBefore(wanted) && lastAttempt.plus(LOAD_RETRY).isAfter(now)) {
            return false;
        }
        lastAttempt = now;
        // from yesterday: its last trips run past midnight
        TransitNetwork network = source.load(Times.local(now).toLocalDate().minusDays(1), daysAhead + 2);
        loaded = new Loaded(network, places(network), now);
        return true;
    }

    /** False until the first timetable is loaded: there is nothing to answer from. */
    public boolean ready() {
        return loaded != null;
    }

    private static PlanJson.Places places(TransitNetwork network) {
        Collator pl = Collator.getInstance(Locale.forLanguageTag("pl"));
        return new PlanJson.Places(network.lastDay().toString(), network.places().stream()
                .sorted(Comparator.comparing(Place::name, pl).thenComparing(Place::town, pl))
                .map(p -> new PlanJson.Place(p.id(), p.name(), p.town().isEmpty() || p.town().equals("Warszawa") ? null
                        : p.town(), p.aliases(), degrees(p.lat()), degrees(p.lon()),
                        p.modes().stream().map(PlannerService::mode).toList(), p.lines())).toList());
    }

    /** Every place to choose from. */
    public PlanJson.Places places() {
        return loaded.places();
    }

    public boolean knows(String placeId) {
        return loaded.network().place(placeId) != null;
    }

    /** Whether connections can be searched for at that moment: from today to the last day of the timetable. */
    public boolean covers(Instant at) {
        LocalDate day = Times.local(at).toLocalDate();
        return !day.isBefore(Times.local(clock.instant()).toLocalDate()) && !day.isAfter(loaded.network().lastDay());
    }

    // ---------------------------------------------------------------- connections

    /** The next connections between two places (their ids), setting off at {@code at} or later; null: now. */
    public PlanJson.Plan plan(String fromId, String toId, Instant at, Choice choice) {
        TransitNetwork network = loaded.network();
        Live now = live(network);
        var question = new Question(fromId, toId, at, choice, now.times().asOf());
        synchronized (answers) {
            PlanJson.Plan known = answers.get(question);
            if (known != null) {
                return known;
            }
        }
        PlanJson.Plan plan = plan(network, now, network.place(fromId), network.place(toId), at, choice);
        synchronized (answers) {
            answers.put(question, plan);
        }
        return plan;
    }

    private PlanJson.Plan plan(TransitNetwork network, Live now, Place from, Place to, Instant at, Choice choice) {
        Instant asOf = now.times().asOf();
        Instant moment = at == null ? asOf : at;
        boolean forecast = !moment.isBefore(asOf.minus(NOW_TOLERANCE)) && nearFuture(moment, asOf);
        Live traffic = forecast ? now : new Live(network, new LiveTimes(network, asOf), Map.of(), now.positions());

        List<PlanJson.Journey> journeys = new ArrayList<>();
        walkOnly(network, from, to, moment).ifPresent(journeys::add);
        for (Itinerary it : search(traffic, from, to, network.seconds(moment), forecast, choice)) {
            journeys.add(journey(traffic, it, forecast, choice));
        }
        return new PlanJson.Plan(Times.local(moment).format(TimeFormat.DATE_TIME_INPUT.formatter()), moment.getEpochSecond(),
                at == null, forecast, now.positions(), point(from), point(to), journeys);
    }

    private static boolean nearFuture(Instant moment, Instant asOf) {
        return Times.local(moment).toLocalDate().equals(Times.local(asOf).toLocalDate())
                || moment.isBefore(asOf.plus(FORECAST_AHEAD));
    }

    private List<Itinerary> search(Live traffic, Place from, Place to, int start, boolean forecast, Choice choice) {
        TransitNetwork network = traffic.network();
        LiveTimes times = traffic.times();
        Raptor raptor = new Raptor(network, times, choice);
        List<Itinerary> kept = new ArrayList<>();
        int at = start;
        for (int n = 0; n < SEARCHES && kept.size() <= SHOWN; n++) {
            List<Itinerary> found = raptor.search(from.stops(), to.stops(), at);
            for (int r = 0; r < REPEATS && forecast && forecastTrips(traffic, found); r++) {
                found = raptor.search(from.stops(), to.stops(), at);
            }
            if (found.isEmpty()) {
                break;
            }
            int earliest = found.stream().mapToInt(i -> i.start(times)).min().orElseThrow();
            if (earliest > start + HORIZON_S) {
                break;
            }
            for (Itinerary it : found) {
                if (feasible(times, it, choice) && kept.stream().noneMatch(k -> beats(times, k, it))) {
                    kept.removeIf(k -> beats(times, it, k));
                    kept.add(it);
                }
            }
            at = Math.max(at, earliest) + 1;
        }
        kept.sort(Comparator.<Itinerary>comparingInt(i -> i.start(times)).thenComparingInt(i -> i.end(times)));
        return kept.subList(0, Math.min(SHOWN, kept.size()));
    }

    /** {@code a} sets off no earlier and arrives no later than {@code b}, counting a change as a few minutes. */
    private static boolean beats(LiveTimes times, Itinerary a, Itinerary b) {
        return a.start(times) >= b.start(times) && a.end(times) + CHANGE_COST_S * a.rides().size()
                <= b.end(times) + CHANGE_COST_S * b.rides().size();
    }

    /** Whether every change still works by the expected times (the last forecasts may have come after the search). */
    private static boolean feasible(LiveTimes times, Itinerary it, Choice choice) {
        int ready = Integer.MIN_VALUE;
        for (Itinerary.Part part : it.parts()) {
            if (part instanceof Itinerary.Walk w) {
                ready = ready == Integer.MIN_VALUE ? ready : ready + w.seconds();
            } else if (part instanceof Itinerary.Ride r) {
                if (times.departure(r.pattern(), r.trip(), r.board()) < ready) {
                    return false;
                }
                ready = times.arrival(r.pattern(), r.trip(), r.alight()) + choice.changeS();
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- expected times

    private static long key(int pattern, int trip) {
        return (long) pattern << 32 | trip;
    }

    /** The traffic now, or up to {@link #LIVE_KEPT} ago; computed by one request, the others wait for it. */
    private Live live(TransitNetwork network) {
        synchronized (liveLock) {
            Instant now = clock.instant();
            if (live == null || live.network() != network || live.times().asOf().plus(LIVE_KEPT).isBefore(now)) {
                live = readTraffic(network, now);
            }
            return live;
        }
    }

    private Live readTraffic(TransitNetwork network, Instant now) {
        record TripDay(String tripId, LocalDate day) {}
        Map<TripDay, LiveTracking.TripProgress> moving = new HashMap<>();
        for (var p : tracking.activeTrips()) {
            moving.putIfAbsent(new TripDay(p.trip().tripId(), p.trip().serviceDate()), p);
        }
        var state = tracking.state();
        Map<TripDay, VehicleView> views = new HashMap<>();
        for (VehicleView v : state.views().values()) {
            if (v.status() != null && v.status().trip() != null) {
                views.putIfAbsent(new TripDay(v.status().trip().tripId(), v.status().trip().serviceDate()), v);
            }
        }
        LiveTimes times = new LiveTimes(network, now);
        Map<Long, Seen> seen = new HashMap<>();
        LocalDate today = Times.local(now).toLocalDate();
        for (int p = 0; p < network.patterns().size() && !moving.isEmpty(); p++) {
            Pattern pattern = network.patterns().get(p);
            for (int t = 0; t < pattern.trips().length; t++) {
                Trip trip = pattern.trips()[t];
                if (trip.day().isAfter(today)) {
                    break;                                          // by start, so only later ones follow
                }
                var id = new TripDay(trip.id(), trip.day());
                var progress = moving.get(id);
                if (progress == null) {
                    continue;
                }
                VehicleView v = views.get(id);
                boolean lost = progress.lostSince() != null;
                // with no stop measured yet the forecast would take it for one still standing at the first stop
                if (!lost && !progress.passages().isEmpty()) {
                    forecast(network, times, p, t, progress.schedule(), LiveTimes.Basis.POSITION);
                }
                if (v != null) {
                    var last = v.status().lastPassage();
                    seen.put(key(p, t), new Seen(v.reading().lat(), v.reading().lon(), v.reading().time(),
                            last == null ? null : StopNames.base(progress.trip().stops().get(last.index()).name()),
                            v.status().delayMin(), lost));
                }
            }
        }
        boolean positions = state.lastPoll() != null && state.lastPoll().plus(POSITIONS_STALE).isAfter(now);
        return new Live(network, times, seen, positions);
    }

    /** Forecasts the found rides whose vehicle has not set off yet; whether any forecast was added. */
    private boolean forecastTrips(Live traffic, List<Itinerary> found) {
        TransitNetwork network = traffic.network();
        LiveTimes times = traffic.times();
        int now = network.seconds(times.asOf());
        boolean added = false;
        for (Itinerary it : found) {
            for (Itinerary.Ride r : it.rides()) {
                Pattern pattern = network.patterns().get(r.pattern());
                Trip trip = pattern.trips()[r.trip()];
                if (pattern.mode() != TransportMode.METRO && times.get(r.pattern(), r.trip()) == null
                        && !measured(traffic.seen().get(key(r.pattern(), r.trip())))
                        && trip.departure(0) >= now - UNSEEN_AFTER_S && nearFuture(network.instant(trip.start()), times.asOf())) {
                    added |= forecast(network, times, r.pattern(), r.trip(), schedule(network, pattern, trip),
                            LiveTimes.Basis.MODEL);
                }
            }
        }
        return added;
    }

    private static boolean measured(Seen seen) {
        return seen != null && seen.lastStop() != null;
    }

    private boolean forecast(TransitNetwork network, LiveTimes times, int p, int t, TripSchedule schedule,
                             LiveTimes.Basis basis) {
        Pattern pattern = network.patterns().get(p);
        Trip trip = pattern.trips()[t];
        Map<Integer, Instant> passed = new HashMap<>();
        schedule.stops().stream().filter(s -> s.actual() != null).forEach(s -> passed.put(s.seq(), s.actual()));
        int n = pattern.stops().length;
        int[] at = new int[n];
        int[] p10 = new int[n];
        int[] p90 = new int[n];
        int gone = network.seconds(times.asOf()) - 60;
        boolean any = false;
        for (int i = 0; i < n; i++) {
            Instant actual = passed.get(pattern.seqs()[i]);
            Forecast f = actual != null ? null : forecaster.forecast(schedule, pattern.seqs()[i], times.asOf()).orElse(null);
            // no forecast and not measured: the vehicle passed it before it was first seen
            at[i] = f != null ? network.seconds(f.at()) : actual != null ? Math.min(gone, network.seconds(actual))
                    : Math.min(gone, trip.departure(i));
            p10[i] = f != null && f.p10() != null ? network.seconds(f.p10()) : at[i];
            p90[i] = f != null && f.p90() != null ? network.seconds(f.p90()) : at[i];
            any |= f != null;
        }
        if (any) {
            times.put(p, t, new LiveTimes.Expected(at, p10, p90, basis));
        }
        return any;
    }

    /** The trip as the forecast reads it, with nothing measured yet. */
    private static TripSchedule schedule(TransitNetwork network, Pattern pattern, Trip trip) {
        List<TripSchedule.Stop> stops = new ArrayList<>();
        for (int i = 0; i < pattern.stops().length; i++) {
            Stop s = network.stops().get(pattern.stops()[i]);
            stops.add(new TripSchedule.Stop(pattern.seqs()[i], s.id(), s.name(), pattern.onRequest()[i], s.lat(), s.lon(),
                    network.instant(trip.departure(i)), null, null, null));
        }
        return new TripSchedule(trip.id(), pattern.line(), trip.headsign(), trip.directionId(), "", stops);
    }

    // ---------------------------------------------------------------- the answer

    private Optional<PlanJson.Journey> walkOnly(TransitNetwork network, Place from, Place to, Instant moment) {
        Walk best = null;
        int start = -1;
        for (int a : from.stops()) {
            for (Walk w : network.walksFrom(a)) {
                // on the street, not from platform to platform
                if (network.stops().get(w.to()).place() == network.stops().get(to.stops()[0]).place()
                        && (best == null || w.seconds() < best.seconds())) {
                    best = w;
                    start = a;
                }
            }
        }
        if (best == null) {
            return Optional.empty();
        }
        PlanJson.Leg leg = walk(network, start, best.to(), network.seconds(moment), best.seconds());
        int min = leg.durationMin();
        return Optional.of(new PlanJson.Journey("walk", leg.departureAt(), leg.departureExpected(), leg.arrivalAt(),
                leg.arrivalExpected(), min, new PlanJson.Scheduled(leg.departureExpected(), leg.arrivalExpected(), min), 0,
                null, null, false, 0, min, false, List.of(leg)));
    }

    private PlanJson.Journey journey(Live traffic, Itinerary it, boolean forecast, Choice choice) {
        TransitNetwork network = traffic.network();
        LiveTimes times = traffic.times();
        int start = it.start(times);
        int end = it.end(times);
        List<PlanJson.Leg> legs = new ArrayList<>();
        StringBuilder id = new StringBuilder();
        int clockS = start;                                         // where the traveller is up to, by the expected times
        int latest = start;                                         // ... and if the ride before runs late (its p90)
        boolean riding = false;
        boolean forecasted = false;
        for (Itinerary.Part part : it.parts()) {
            if (part instanceof Itinerary.Walk w) {
                legs.add(walk(network, w.from(), w.to(), clockS, w.seconds()));
                clockS += w.seconds();
                latest += w.seconds();
            } else if (part instanceof Itinerary.Ride r) {
                LiveTimes.Expected e = times.get(r.pattern(), r.trip());
                PlanJson.Leg leg = ride(traffic, r, riding ? clockS : -1, latest, forecast);
                legs.add(leg);
                id.append(network.patterns().get(r.pattern()).trips()[r.trip()].id()).append('@')
                        .append(network.patterns().get(r.pattern()).trips()[r.trip()].start()).append('+').append(r.board()).append(' ');
                clockS = times.arrival(r.pattern(), r.trip(), r.alight());
                latest = e == null ? clockS : e.p90()[r.alight()];
                riding = true;
                forecasted |= e != null;
            }
        }
        Itinerary.Ride last = it.rides().getLast();
        LiveTimes.Expected e = times.get(last.pattern(), last.trip());
        int after = end - times.arrival(last.pattern(), last.trip(), last.alight());
        PlanJson.Scheduled scheduled = byTimetable(network, it, choice);
        int duration = minutes(end - start);
        return new PlanJson.Journey(id.toString().strip(), epoch(network, start), hm(network, start), epoch(network, end),
                hm(network, end), duration, scheduled, duration - scheduled.durationMin(),
                e == null ? null : hm(network, e.p10()[last.alight()] + after),
                e == null ? null : hm(network, e.p90()[last.alight()] + after), forecasted, it.rides().size() - 1,
                minutes(it.walkSeconds()), legs.stream().anyMatch(PlanJson.Leg::tight), legs);
    }

    /**
     * The same way as the timetable promises it: the first ride at its scheduled time, then at each change the next trip
     * of the same line that can be made.
     */
    private static PlanJson.Scheduled byTimetable(TransitNetwork network, Itinerary it, Choice choice) {
        int start = -1;
        int before = 0;
        int at = 0;
        for (Itinerary.Part part : it.parts()) {
            if (part instanceof Itinerary.Walk w) {
                before = start < 0 ? w.seconds() : 0;
                at += w.seconds();
            } else if (part instanceof Itinerary.Ride r) {
                Trip[] trips = network.patterns().get(r.pattern()).trips();
                Trip trip = trips[r.trip()];
                if (start < 0) {
                    start = trip.departure(r.board()) - before;
                } else {
                    int ready = at + choice.changeS();
                    int t = r.trip();
                    while (t > 0 && trips[t - 1].departure(r.board()) >= ready) {
                        t--;
                    }
                    while (t < trips.length - 1 && trips[t].departure(r.board()) < ready) {
                        t++;
                    }
                    trip = trips[t];
                }
                at = trip.arrival(r.alight());
            }
        }
        return new PlanJson.Scheduled(hm(network, start), hm(network, at), minutes(at - start));
    }

    private static PlanJson.Leg walk(TransitNetwork network, int from, int to, int at, int seconds) {
        PlanJson.Point a = point(network.stops().get(from));
        PlanJson.Point b = point(network.stops().get(to));
        String departure = hm(network, at);
        String arrival = hm(network, at + seconds);
        return new PlanJson.Leg("walk", null, null, null, a, b, epoch(network, at), departure, departure, null,
                epoch(network, at + seconds), arrival, arrival, null, Math.max(1, minutes(seconds)), null, false, null, null,
                null, null, null, null, List.of(), List.of(new double[] {a.lat(), a.lon()}, new double[] {b.lat(), b.lon()}));
    }

    /** {@code ready}: when the traveller gets to the stop after a change (-1: the first ride); {@code latest}: ... at worst. */
    private PlanJson.Leg ride(Live traffic, Itinerary.Ride r, int ready, int latest, boolean forecast) {
        TransitNetwork network = traffic.network();
        LiveTimes times = traffic.times();
        Pattern pattern = network.patterns().get(r.pattern());
        Trip trip = pattern.trips()[r.trip()];
        LiveTimes.Expected e = times.get(r.pattern(), r.trip());
        boolean metro = pattern.mode() == TransportMode.METRO;
        Seen seen = traffic.seen().get(key(r.pattern(), r.trip()));
        int departure = times.departure(r.pattern(), r.trip(), r.board());
        int arrival = times.arrival(r.pattern(), r.trip(), r.alight());

        List<PlanJson.PathStop> stops = new ArrayList<>();
        for (int i = r.board(); i <= r.alight(); i++) {
            if (pattern.boards()[i]) {
                Stop s = network.stops().get(pattern.stops()[i]);
                stops.add(new PlanJson.PathStop(s.name(), s.code(), degrees(s.lat()), degrees(s.lon()),
                        hm(network, i == r.alight() ? trip.arrival(i) : trip.departure(i)),
                        hm(network, i == r.alight() ? arrival : times.departure(r.pattern(), r.trip(), i))));
            }
        }
        boolean due = trip.departure(0) < network.seconds(times.asOf()) - UNSEEN_AFTER_S;
        String source = metro ? "frequency" : e != null ? e.basis() == LiveTimes.Basis.POSITION ? "live" : "forecast"
                : !forecast || !due || !traffic.positions() ? "schedule"
                : seen != null && !seen.lost() ? "unmeasured" : "unseen";
        PlanJson.Vehicle vehicle = seen == null ? null : new PlanJson.Vehicle(degrees(seen.lat()), degrees(seen.lon()),
                Math.max(0, Math.round(Times.seconds(seen.time(), times.asOf()))), seen.lastStop(),
                seen.delayMin() == null ? null : Precision.TENTH.round(seen.delayMin()));
        Stop to = network.stops().get(pattern.stops()[r.alight()]);
        return new PlanJson.Leg("ride", mode(pattern.mode()), pattern.line(), trip.headsign(),
                point(network.stops().get(pattern.stops()[r.board()])), point(to), epoch(network, departure),
                hm(network, trip.departure(r.board())), hm(network, departure),
                e == null ? null : delay(departure - trip.departure(r.board())), epoch(network, arrival),
                hm(network, trip.arrival(r.alight())), hm(network, arrival),
                e == null ? null : delay(arrival - trip.arrival(r.alight())), minutes(arrival - departure),
                ready < 0 ? null : Math.max(0, (departure - ready) / 60), ready >= 0 && !metro && departure - ready < TIGHT_S && latest > departure, source,
                metro ? trip.headwayS() : null, vehicle, trip.directionId(), to.id(),
                epoch(network, trip.arrival(r.alight())), stops, path(network, trip.shapeId(), stops));
    }

    /** The route from the first to the last of the stops; straight between them when the feed has no shape. */
    static List<double[]> path(TransitNetwork network, String shapeId, List<PlanJson.PathStop> stops) {
        float[] shape = network.shape(shapeId);
        if (shape != null && stops.size() > 1) {
            List<double[]> out = new ArrayList<>();
            int at = 0;
            for (PlanJson.PathStop s : stops) {                     // stop by stop, so a route that crosses itself is followed
                int next = nearest(shape, s.lat(), s.lon(), at);
                for (int i = at + 1; !out.isEmpty() && i <= next; i++) {
                    out.add(new double[] {degrees(shape[2 * i]), degrees(shape[2 * i + 1])});
                }
                if (out.isEmpty()) {
                    out.add(new double[] {degrees(shape[2 * next]), degrees(shape[2 * next + 1])});
                }
                at = next;
            }
            if (out.size() > 1) {
                return out;
            }
        }
        return stops.stream().map(s -> new double[] {s.lat(), s.lon()}).toList();
    }

    /** The first point from {@code from} on where the route comes closest to the stop: within reach, not on a later pass. */
    private static int nearest(float[] shape, double lat, double lon, int from) {
        double k = Math.cos(Math.toRadians(lat));
        double close = 60 / 111_000.0;                              // about 60 m, squared below
        int best = from;
        double bestD = Double.MAX_VALUE;
        for (int i = from; i < shape.length / 2; i++) {
            double dy = shape[2 * i] - lat;
            double dx = (shape[2 * i + 1] - lon) * k;
            double d = dx * dx + dy * dy;
            if (d < bestD) {
                bestD = d;
                best = i;
            } else if (bestD < close * close && d > 16 * close * close) {
                break;                                              // passed it
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- earlier days

    /** How late the same run (line, direction, stop and time of day) was on the {@value #HISTORY_DAYS} days before. */
    public PlanJson.Usual usual(String line, String directionId, String stopId, Instant scheduled) {
        List<Instant> before = new ArrayList<>();
        for (int d = 1; d <= HISTORY_DAYS; d++) {
            before.add(Times.local(scheduled).minusDays(d).toInstant());
        }
        List<Double> delays = history.delays(line, directionId, stopId, before).stream().sorted().toList();
        int n = delays.size();
        if (n == 0) {
            return new PlanJson.Usual(0, null, null, null);
        }
        double median = n % 2 == 1 ? delays.get(n / 2) : (delays.get(n / 2 - 1) + delays.get(n / 2)) / 2;
        return new PlanJson.Usual(n, Precision.TENTH.round(median), Precision.TENTH.round(delays.getFirst()),
                Precision.TENTH.round(delays.getLast()));
    }

    // ---------------------------------------------------------------- small conversions

    private static String mode(TransportMode m) {
        return m.name().toLowerCase(Locale.ROOT);
    }

    private static PlanJson.Point point(Stop s) {
        return new PlanJson.Point(s.name(), s.code(), degrees(s.lat()), degrees(s.lon()));
    }

    private static PlanJson.Point point(Place p) {
        return new PlanJson.Point(p.name(), null, degrees(p.lat()), degrees(p.lon()));
    }

    private static double degrees(double v) {
        return Math.round(v * 1e5) / 1e5;                           // about 1 m
    }

    private static int minutes(int seconds) {
        return (int) Math.round(seconds / 60.0);
    }

    private static double delay(int seconds) {
        return Precision.TENTH.round(seconds / 60.0);
    }

    private static long epoch(TransitNetwork network, int seconds) {
        return network.instant(seconds).getEpochSecond();
    }

    private static String hm(TransitNetwork network, int seconds) {
        return Times.hm(network.instant(seconds));
    }
}
