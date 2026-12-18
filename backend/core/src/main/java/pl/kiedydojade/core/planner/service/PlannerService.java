package pl.kiedydojade.core.planner.service;

import java.text.Collator;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.domain.bus.FleetBus;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.timetable.Ride;
import pl.kiedydojade.domain.timetable.StopNames;
import pl.kiedydojade.domain.enums.Precision;
import pl.kiedydojade.domain.enums.TimeFormat;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.timetable.TripSchedule;
import pl.kiedydojade.core.bus.port.FleetHistory;
import pl.kiedydojade.core.forecast.forecaster.NaiveForecaster;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.core.planner.port.RideSearch;
import pl.kiedydojade.core.timetable.port.TimetableView;

/**
 * What the trip planner (the app's main page, for riders) shows: pick where you get on and off, see the next buses that go
 * there directly with the expected departure, arrival and delay. One line for now (the first of
 * {@code kiedy.lines}); no changes between lines.
 *
 * <p>The expected times come from the app's forecaster. Next to them each bus carries the delay at B as estimated by
 * every model the page compares (the naive keep-delay and the app's forecaster), each with its p10-p90 range. A bus is
 * "live" only when the tracker has real data on it: it is on the fleet map now, or was measured at a stop recently.
 */
@Service
public class PlannerService {
    /** How many buses the page lists. */
    static final int SHOWN = 5;
    /** A bus scheduled this long before the chosen moment may still be coming if it is late. */
    static final long LOOK_BACK_S = 30 * 60;
    /** A bus expected at A more than this before the chosen moment is taken as gone. */
    static final long GONE_AFTER_S = 60;

    private final TimetableView view;
    private final RideSearch search;
    private final FleetHistory history;
    private final Forecaster forecaster;
    /** The models whose estimates the page shows side by side: the naive one first, then the app's own. */
    private final List<Forecaster> compared;
    private final KiedyProperties props;
    private final Clock clock;

    public PlannerService(TimetableView view, RideSearch search, FleetHistory history, Forecaster forecaster,
                          KiedyProperties props, Clock clock) {
        this.view = view;
        this.search = search;
        this.history = history;
        this.forecaster = forecaster;
        Forecaster naive = new NaiveForecaster();
        this.compared = naive.version().equals(forecaster.version()) ? List.of(forecaster) : List.of(naive, forecaster);
        this.props = props;
        this.clock = clock;
    }

    /** The stops of the line on that day ({@code null}: today), each with the stops reachable from it. */
    public PlanJson.Stops stops(LocalDate date) {
        String line = line();
        LocalDate day = date == null ? Times.local(clock.instant()).toLocalDate() : date;
        Collator pl = Collator.getInstance(Locale.forLanguageTag("pl"));
        Map<String, Set<String>> reach = new TreeMap<>(pl);
        for (var direction : view.directions(line, day)) {
            List<String> names = direction.stops().stream().map(s -> StopNames.base(s.name())).toList();
            for (int i = 0; i < names.size(); i++) {
                Set<String> to = reach.computeIfAbsent(names.get(i), k -> new LinkedHashSet<>());
                for (int j = i + 1; j < names.size(); j++) {
                    if (!names.get(j).equals(names.get(i))) {
                        to.add(names.get(j));
                    }
                }
            }
        }
        return new PlanJson.Stops(line, day.toString(), reach.entrySet().stream()
                .map(e -> new PlanJson.StopName(e.getKey(), e.getValue().stream().sorted(pl).toList())).toList());
    }

    /**
     * The next buses from {@code from} to {@code to} (two different stop names, without the pole code) after
     * {@code at}, {@code null} for now.
     */
    public PlanJson.Plan plan(String from, String to, Instant at) {
        String line = line();
        Instant now = clock.instant();
        boolean live = at == null;
        Instant moment = live ? now : at;
        LocalDate day = Times.local(moment).toLocalDate();

        Map<String, FleetBus> buses = null;     // read once, only if some ride is on the road
        List<PlanJson.Ride> out = new ArrayList<>();
        for (Ride ride : search.rides(line, from, to, day, moment.minusSeconds(LOOK_BACK_S), SHOWN * 6)) {
            TripSchedule trip = history.tripAt(ride.tripId(), moment).orElse(null);
            TripSchedule.Stop a = stop(trip, ride.fromSeq());
            if (a != null && a.actual() != null) {
                continue;                               // already left A
            }
            Optional<Forecast> dep = trip == null ? Optional.empty() : forecaster.forecast(trip, ride.fromSeq(), moment);
            Instant departure = dep.map(Forecast::at).orElse(ride.fromScheduled());
            if (departure.isBefore(moment.minusSeconds(GONE_AFTER_S))) {
                continue;                               // should have left already
            }
            Optional<Forecast> arr = trip == null ? Optional.empty() : forecaster.forecast(trip, ride.toSeq(), moment);
            Instant arrival = arr.map(Forecast::at).orElse(ride.toScheduled());
            if (arrival.isBefore(departure)) {
                arrival = departure.plus(java.time.Duration.between(ride.fromScheduled(), ride.toScheduled()));
            }
            FleetBus bus = null;
            if (trip != null && !moment.isAfter(now)) {
                if (buses == null) {
                    buses = new HashMap<>();
                    for (FleetBus b : history.recordedAt(moment)) {
                        if (b.tripId() != null) {
                            buses.putIfAbsent(b.tripId(), b);
                        }
                    }
                }
                bus = buses.get(ride.tripId());
            }
            out.add(ride(ride, trip, dep, departure, arrival, bus, moment));
            if (out.size() == SHOWN) {
                break;
            }
        }
        return new PlanJson.Plan(Times.local(moment).format(TimeFormat.DATE_TIME_INPUT.formatter()),
                moment.getEpochSecond(), live, line, from, to, out);
    }

    /** How many earlier days the "typical" delay of a run looks at. */
    static final int HISTORY_DAYS = 7;

    /**
     * The delay at B over the runs of one brigade between A and B on the day of {@code at} ({@code null}: now): measured
     * for the runs that reached B, forecast with its range for those still to come, and what the same run did on
     * the {@value #HISTORY_DAYS} days before. {@code chosenTrip} is echoed so the page can mark the picked run.
     */
    public PlanJson.Brigade brigade(String from, String to, String brigade, String chosenTrip, Instant at) {
        String line = line();
        Instant moment = at == null ? clock.instant() : at;
        LocalDate day = Times.local(moment).toLocalDate();
        List<PlanJson.BrigadeRun> out = new ArrayList<>();
        for (Ride r : brigadeRides(line, from, to, brigade, day)) {
            TripSchedule trip = history.tripAt(r.tripId(), moment).orElse(null);
            TripSchedule.Stop b = stop(trip, r.toSeq());
            String status = "ahead";
            Double delay = null, fc = null, lo = null, hi = null, current = null;
            if (trip != null) {
                for (TripSchedule.Stop s : trip.stops()) {
                    if (s.actual() != null && !s.actual().isAfter(moment) && s.delayMin() != null) {
                        current = Precision.TENTH.round(s.delayMin());
                        status = "running";
                    }
                }
                if (b != null && b.actual() != null && !b.actual().isAfter(moment) && b.delayMin() != null) {
                    status = "done";
                    delay = Precision.TENTH.round(b.delayMin());
                } else {
                    Optional<Forecast> f = forecaster.forecast(trip, r.toSeq(), moment);
                    if (f.isPresent()) {
                        fc = minutes(r.toScheduled(), f.get().at());
                        if (f.get().p10() != null && f.get().p90() != null) {
                            lo = minutes(r.toScheduled(), f.get().p10());
                            hi = minutes(r.toScheduled(), f.get().p90());
                        }
                    }
                }
            }
            out.add(new PlanJson.BrigadeRun(r.tripId(), Times.hm(r.fromScheduled()), Times.hm(r.toScheduled()), status,
                    delay, fc, lo, hi, current, null));
        }
        // earlier days: the delay at B of the run leaving A at the same time, by that day's timetable
        Map<String, List<Double>> before = new HashMap<>();
        for (int k = 1; k <= HISTORY_DAYS; k++) {
            LocalDate d = day.minusDays(k);
            Instant seen = d.plusDays(2).atStartOfDay(Times.LOCAL).toInstant();
            for (Ride r : brigadeRides(line, from, to, brigade, d)) {
                history.tripAt(r.tripId(), seen).map(t -> stop(t, r.toSeq()))
                        .filter(s -> s.actual() != null && s.delayMin() != null)
                        .ifPresent(s -> before.computeIfAbsent(Times.hm(r.fromScheduled()), x -> new ArrayList<>())
                                .add(Precision.TENTH.round(s.delayMin())));
            }
        }
        List<PlanJson.BrigadeRun> runs = out.stream().map(r -> {
            List<Double> v = before.get(r.departureScheduled());
            if (v == null || v.isEmpty()) {
                return r;
            }
            List<Double> sorted = v.stream().sorted().toList();
            double median = sorted.size() % 2 == 1 ? sorted.get(sorted.size() / 2)
                    : (sorted.get(sorted.size() / 2 - 1) + sorted.get(sorted.size() / 2)) / 2;
            return new PlanJson.BrigadeRun(r.tripId(), r.departureScheduled(), r.arrivalScheduled(), r.status(),
                    r.delayMin(), r.forecastMin(), r.lo(), r.hi(), r.currentDelayMin(),
                    new PlanJson.Typical(sorted.size(), Precision.TENTH.round(median), sorted.getFirst(), sorted.getLast()));
        }).toList();
        return new PlanJson.Brigade(line, brigade, from, to, day.toString(), chosenTrip, runs);
    }

    /** The runs of one brigade from A to B on a day, by departure. */
    private List<Ride> brigadeRides(String line, String from, String to, String brigade, LocalDate day) {
        Instant start = day.atStartOfDay(Times.LOCAL).toInstant();
        return search.rides(line, from, to, day, start, 400).stream()
                .filter(r -> brigade.equals(r.brigade()) && Times.local(r.fromScheduled()).toLocalDate().equals(day))
                .toList();
    }

    private PlanJson.Ride ride(Ride r, TripSchedule trip, Optional<Forecast> dep, Instant departure, Instant arrival,
                               FleetBus bus, Instant moment) {
        boolean measured = dep.isPresent();
        List<PlanJson.PathStop> stops = new ArrayList<>();
        PlanJson.LastSeen lastSeen = null;
        boolean recent = false;
        if (trip != null) {
            for (TripSchedule.Stop s : trip.stops()) {
                if (s.seq() >= r.fromSeq() && s.seq() <= r.toSeq()) {
                    stops.add(new PlanJson.PathStop(StopNames.base(s.name()), s.lat(), s.lon(),
                            Times.hm(s.seq() == r.toSeq() ? r.toScheduled() : s.scheduled())));
                }
                if (s.actual() != null && !s.actual().isAfter(moment)) {
                    recent = !s.actual().isBefore(moment.minus(NaiveForecaster.MAX_AGE));
                    lastSeen = new PlanJson.LastSeen(StopNames.base(s.name()),
                            s.delayMin() == null ? null : Precision.TENTH.round(s.delayMin()), Times.seconds(s.actual(), moment) < 0
                            ? 0 : Math.round(Times.seconds(s.actual(), moment)));
                }
            }
        }
        boolean live = bus != null || recent;
        return new PlanJson.Ride(r.tripId(), r.line(), r.brigade(), r.headsign(), StopNames.base(r.fromStop()),
                StopNames.base(r.toStop()), Times.hm(r.fromScheduled()), Times.hm(departure), departure.getEpochSecond(),
                measured ? minutes(r.fromScheduled(), departure) : null, Times.hm(r.toScheduled()), Times.hm(arrival),
                arrival.getEpochSecond(), measured ? minutes(r.toScheduled(), arrival) : null,
                (int) Math.round(Times.seconds(departure, arrival) / 60), Math.max(0, stops.size() - 1),
                live ? "live" : measured ? "forecast" : "schedule", dep.map(Forecast::model).orElse(null),
                estimates(r, trip, moment), lastSeen,
                bus == null ? null : new PlanJson.Bus(bus.lat(), bus.lon(),
                        Math.max(0, Math.round(Times.seconds(bus.time(), moment)))),
                stops, path(trip, stops));
    }

    /** The delay at B by each compared model that has a forecast, with half its p10-p90 range. */
    private List<PlanJson.Estimate> estimates(Ride r, TripSchedule trip, Instant moment) {
        if (trip == null) {
            return List.of();
        }
        List<PlanJson.Estimate> out = new ArrayList<>();
        for (Forecaster m : compared) {
            m.forecast(trip, r.toSeq(), moment).ifPresent(f -> out.add(new PlanJson.Estimate(m.version(),
                    minutes(r.toScheduled(), f.at()), f.p10() == null || f.p90() == null ? null
                    : Precision.TENTH.round(Times.seconds(f.p10(), f.p90()) / 120))));
        }
        return out;
    }

    /** The route shape from A to B; straight between the stops when the shape was not stored. */
    static List<double[]> path(TripSchedule trip, List<PlanJson.PathStop> stops) {
        List<double[]> straight = stops.stream().map(s -> new double[] {s.lat(), s.lon()}).toList();
        if (trip == null || trip.shape().isEmpty() || stops.size() < 2) {
            return straight;
        }
        List<double[]> shape = trip.shape();
        var a = stops.getFirst();
        var b = stops.getLast();
        int ia = nearest(shape, a.lat(), a.lon(), 0);
        int ib = nearest(shape, b.lat(), b.lon(), ia);
        if (ib <= ia) {
            return straight;
        }
        List<double[]> out = new ArrayList<>();
        out.add(new double[] {a.lat(), a.lon()});
        out.addAll(shape.subList(ia, ib + 1));
        out.add(new double[] {b.lat(), b.lon()});
        return out;
    }

    private static int nearest(List<double[]> shape, double lat, double lon, int from) {
        int best = from;
        double bestD = Double.MAX_VALUE;
        double k = Math.cos(Math.toRadians(lat));
        for (int i = from; i < shape.size(); i++) {
            double dy = shape.get(i)[0] - lat, dx = (shape.get(i)[1] - lon) * k;
            double d = dx * dx + dy * dy;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private static TripSchedule.Stop stop(TripSchedule trip, int seq) {
        return trip == null ? null : trip.stops().stream().filter(s -> s.seq() == seq).findFirst().orElse(null);
    }

    private String line() {
        return props.lines().getFirst();
    }

    private static double minutes(Instant scheduled, Instant expected) {
        return Precision.TENTH.round(Times.seconds(scheduled, expected) / 60);
    }
}
