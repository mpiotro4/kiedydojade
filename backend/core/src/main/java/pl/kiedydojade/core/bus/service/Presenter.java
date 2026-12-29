package pl.kiedydojade.core.bus.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import pl.kiedydojade.domain.bus.FleetBus;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.forecast.IssuedForecast;
import pl.kiedydojade.domain.enums.Language;
import pl.kiedydojade.domain.enums.MatchStatus;
import pl.kiedydojade.domain.bus.Passage;
import pl.kiedydojade.domain.enums.PassageMethod;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.enums.Precision;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.bus.Status;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.enums.TimeFormat;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.domain.timetable.TripSchedule;
import pl.kiedydojade.domain.bus.VehiclePassage;
import pl.kiedydojade.domain.bus.VehicleView;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.core.bus.tracking.LiveTracking.TripProgress;

/** Domain objects to the JSON the pages read: local display times, rounding, field names. */
final class Presenter {
    private Presenter() {}

    /** After a failed poll, the positions count as gone once the last good one is older than this: one miss is not news. */
    private static final double OFFLINE_AFTER_S = 60;

    static boolean offline(LiveTracking.State state, Instant now) {
        return state.lastError() != null
                && (state.lastPoll() == null || Times.seconds(state.lastPoll(), now) > OFFLINE_AFTER_S);
    }

    static WebJson.LiveSnapshot live(LiveTracking.State state, List<String> lines, Instant now, double maxAgeS,
                                     double lostShownS,
                                     java.time.Duration pollInterval, Language lang) {
        var snap = new WebJson.LiveSnapshot(Times.local(now).format(
                TimeFormat.DATE_TIME.formatter()), lines, new ArrayList<>(),
                new ArrayList<>(), state.lastPoll() != null ? Times.hms(state.lastPoll()) : null, offline(state, now),
                state.lastPoll() == null ? null : Precision.TENTH.round(pollInterval.toMillis() / 1000.0 - Times.seconds(state.lastPoll(), now)));
        List<VehicleView> views = state.views().values().stream()
                .sorted(Comparator.comparing((VehicleView v) -> v.reading().line())
                        .thenComparing(v -> zfill(v.reading().brigade(), 4)))
                .toList();
        for (VehicleView v : views) {
            Reading r = v.reading();
            Status st = v.status();
            double age = Times.seconds(r.time(), now);
            Instant lost = state.lostSince().get(r.vehicle());
            if (age > (lost != null ? Math.max(maxAgeS, lostShownS) : maxAgeS)) {
                continue;
            }
            String rtTrip = v.rt() != null ? v.rt().tripId() : null;
            if (st.status() == MatchStatus.UNMATCHED) {
                snap.unmatched().add(new WebJson.UnmatchedVehicle(r.line(), r.brigade(), r.vehicle(), r.lat(), r.lon(),
                        Math.round(age), Times.hms(r.time()), rtTrip, st.reason().text(lang)));
                continue;
            }
            Trip trip = st.trip();
            Passage lp = st.lastPassage();
            Polyline shape = state.shapes().get(trip.shapeId());
            snap.vehicles().add(new WebJson.MatchedVehicle(r.line(), r.brigade(), r.vehicle(), r.lat(), r.lon(),
                    Math.round(age), Times.hms(r.time()), rtTrip, st.status().code(), st.reason().text(lang), trip.tripId(),
                    trip.headsign(), trip.variant(), Times.hm(trip.start()),
                    lp != null ? lp.stop().name() : null,
                    lp != null ? Times.hm(lp.scheduled()) : null,
                    lp != null ? Times.hms(lp.actual()) : null,
                    lp != null ? lp.method().label(lang) : null,
                    st.delayMin() != null ? Precision.TENTH.round(st.delayMin()) : null, st.delayNote().text(lang),
                    st.enRouteMin() != null ? Precision.TENTH.round(st.enRouteMin()) : null,
                    st.enRouteMin() != null ? st.firstPassage().stop().name() : null,
                    st.enRouteMin() != null && st.firstPassage().index() == 0,
                    v.rt() != null ? v.rt().tripId().equals(trip.tripId()) : null,
                    Math.round(st.distM()), trip.directionId(),
                    shape != null && st.alongM() != null ? Math.round(shape.bearingAt(st.alongM())) : null,
                    lost != null ? Times.hm(lost) : null));
        }
        return snap;
    }

    static WebJson.AtSnapshot at(Instant at, String mode, String note, List<FleetBus> buses) {
        return new WebJson.AtSnapshot(Times.local(at).format(TimeFormat.DATE_TIME.formatter()), mode, note, buses.stream().map(Presenter::atBus).toList());
    }

    /** One moment of a playback, before it is packed. */
    record Moment(long t, String mode, List<FleetBus> buses) {}

    static WebJson.Frames frames(int stepS, String note, List<Moment> moments) {
        Map<WebJson.FrameTrip, Integer> trips = new LinkedHashMap<>();
        Map<String, Integer> stops = new LinkedHashMap<>();
        List<WebJson.Frame> frames = moments.stream().map(m -> new WebJson.Frame(m.t(), m.mode(),
                m.buses().stream().map(b -> frameRow(atBus(b), trips, stops)).toList())).toList();
        return new WebJson.Frames(stepS, note, List.copyOf(trips.keySet()), List.copyOf(stops.keySet()), frames);
    }

    /**
     * [trip, lat, lon, time, status, delay_min, last_stop, last_stop_scheduled, last_stop_actual, bearing]; trip and
     * last_stop are indexes into the answer's lists. The page unpacks it in playback.ts.
     */
    private static List<Object> frameRow(WebJson.AtBus b, Map<WebJson.FrameTrip, Integer> trips,
                                         Map<String, Integer> stops) {
        int trip = trips.computeIfAbsent(new WebJson.FrameTrip(b.line(), b.brigade(), b.vehicle(), b.tripId(),
                b.direction(), b.directionId()), k -> trips.size());
        Integer stop = b.lastStop() == null ? null : stops.computeIfAbsent(b.lastStop(), k -> stops.size());
        return Arrays.asList(trip, b.lat(), b.lon(), b.time(), b.status(), b.delayMin(), stop, b.lastStopScheduled(),
                b.lastStopActual(), b.bearing());
    }

    static WebJson.AtBus atBus(FleetBus b) {
        return new WebJson.AtBus(b.line(), b.brigade(), b.vehicle(), Precision.COORDINATE.round(b.lat()),
                Precision.COORDINATE.round(b.lon()), Times.hms(b.time()),
                b.tripId(), b.headsign(), b.directionId(), b.status(),
                b.delayMin() == null ? null : Precision.TENTH.round(b.delayMin()), b.lastStop(),
                b.lastStopScheduled() == null ? null : Times.hm(b.lastStopScheduled()),
                b.lastStopActual() == null ? null : Times.hms(b.lastStopActual()), b.bearing());
    }

    /** A stored trip as the page's trip table; the route line follows the stored shape, or runs straight between the stops without one. */
    static WebJson.VehicleDetail tripDetail(TripSchedule t, java.util.function.IntFunction<Forecast> forecasts, Language lang) {
        List<WebJson.StopDetail> stops = t.stops().stream().map(s -> new WebJson.StopDetail(s.seq(), s.name(),
                s.requestStop(), s.lat(), s.lon(), Times.hm(s.scheduled()),
                s.actual() == null ? null : Times.hms(s.actual()), PassageMethod.display(s.method(), lang),
                s.delayMin() == null ? null : Precision.TENTH.round(s.delayMin()), forecast(forecasts.apply(s.seq())),
                List.of())).toList();
        return new WebJson.VehicleDetail(t.tripId(), t.line(), t.headsign(), t.directionId(), t.brigade(),
                t.shape().isEmpty() ? t.stops().stream().map(s -> new double[] {Precision.COORDINATE.round(s.lat()), Precision.COORDINATE.round(s.lon())}).toList()
                        : t.shape().stream().map(p -> new double[] {Precision.COORDINATE.round(p[0]), Precision.COORDINATE.round(p[1])}).toList(), stops,
                null, List.of());
    }


    private static WebJson.ForecastJson forecast(Forecast f) {
        return f == null ? null : new WebJson.ForecastJson(Times.hm(f.at()), f.p10() == null ? null : Times.hm(f.p10()),
                f.p90() == null ? null : Times.hm(f.p90()), f.model());
    }

    /** A live trip as the forecast reads it: its timetable with the passages measured so far. */
    static TripSchedule schedule(TripProgress p) {
        return p.schedule();
    }

    /** A live trip as the page's trip table; {@code forecasts} is asked only for the stops not passed yet. */
    static WebJson.VehicleDetail detail(TripProgress p, java.util.function.IntFunction<Forecast> forecasts,
                                        java.util.function.IntFunction<List<IssuedForecast>> issued, Language lang) {
        Trip t = p.trip();
        Map<Integer, Passage> passed = new LinkedHashMap<>();
        p.passages().forEach(x -> passed.put(x.index(), x));
        List<WebJson.StopDetail> stops = new ArrayList<>();
        for (int i = 0; i < t.stops().size(); i++) {
            StopTime s = t.stops().get(i);
            Passage x = passed.get(i);
            stops.add(new WebJson.StopDetail(s.seq(), s.name(), s.requestStop(), s.lat(), s.lon(), Times.hm(s.dep()),
                    x != null ? Times.hms(x.actual()) : null, x != null ? x.method().label(lang) : null,
                    x != null ? Precision.TENTH.round(x.delayMin()) : null, x != null ? null : forecast(forecasts.apply(s.seq())),
                    issued.apply(s.seq()).stream().map(f -> new WebJson.IssuedJson(Times.hm(f.issuedAt()),
                            Times.hm(f.predicted()), f.p10() == null ? null : Times.hm(f.p10()),
                            f.p90() == null ? null : Times.hm(f.p90()), f.model())).toList()));
        }
        return new WebJson.VehicleDetail(t.tripId(), t.line(), t.headsign(), t.directionId(), t.brigade(),
                latLons(p.shapes().get(t.shapeId())), stops,
                p.lostSince() != null ? Times.hm(p.lostSince()) : null,
                p.gaps().stream().map(g -> new WebJson.GapJson(Times.hm(g.from()), Times.hm(g.to()))).toList());
    }

    /**
     * One route per line and direction: the shape most trips use, with its stops, and the other shapes trips of
     * that direction run as variants, most used first, so a bus on a short or extended trip is still on a drawn
     * route (line 112's trips to Karolin are not on its main route to Nowe Bemowo). The shapes are simplified:
     * all lines together have hundreds of thousands of points, more than a browser can draw. {@code lines}: only
     * these; {@code null}: all.
     */
    static WebJson.Routes routes(Timetable tt, Collection<String> lines) {
        Map<String, List<Trip>> groups = new TreeMap<>();
        Set<String> wanted = lines == null ? null : new HashSet<>(lines);
        for (Trip t : tt.trips()) {
            if (wanted != null && !wanted.contains(t.line())) {
                continue;
            }
            groups.computeIfAbsent(t.line() + "\0" + t.directionId(), k -> new ArrayList<>()).add(t);
        }
        List<WebJson.Route> routes = new ArrayList<>();
        for (List<Trip> trips : groups.values()) {
            Map<String, Integer> count = new LinkedHashMap<>();
            trips.forEach(t -> count.merge(t.shapeId(), 1, Integer::sum));
            String best = null;
            for (var e : count.entrySet()) {
                if (best == null || e.getValue() > count.get(best) || (e.getValue().equals(count.get(best))
                        && tt.shapes().get(e.getKey()).lengthM() > tt.shapes().get(best).lengthM())) {
                    best = e.getKey();
                }
            }
            String shapeId = best;
            List<Trip> main = trips.stream().filter(t -> t.shapeId().equals(shapeId)).toList();
            Map<String, Integer> heads = new LinkedHashMap<>();
            main.forEach(t -> heads.merge(t.headsign(), 1, Integer::sum));
            String headsign = null;
            for (var e : heads.entrySet()) {
                if (headsign == null || e.getValue() > heads.get(headsign)) {
                    headsign = e.getKey();
                }
            }
            Trip first = main.getFirst();
            List<List<double[]>> variants = count.entrySet().stream()
                    .filter(e -> !e.getKey().equals(shapeId) && tt.shapes().get(e.getKey()) != null)
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                    .map(e -> routeLatLons(tt.shapes().get(e.getKey())))
                    .toList();
            routes.add(new WebJson.Route(first.line(), first.directionId(), headsign,
                    routeLatLons(tt.shapes().get(shapeId)), variants,
                    first.stops().stream().map(s -> new WebJson.RouteStop(s.name(), s.lat(), s.lon(), s.requestStop()))
                            .toList()));
        }
        return new WebJson.Routes(routes);
    }

    /** how far a simplified route may run from the real shape, metres */
    private static final double ROUTE_TOLERANCE_M = 3;

    private static List<double[]> latLons(Polyline shape) {
        return shape == null ? List.of() : rounded(shape.latLons());
    }

    private static List<double[]> routeLatLons(Polyline shape) {
        return shape == null ? List.of() : rounded(shape.simplifiedLatLons(ROUTE_TOLERANCE_M));
    }

    private static List<double[]> rounded(List<double[]> latLons) {
        return latLons.stream().map(p -> new double[] {Precision.COORDINATE.round(p[0]), Precision.COORDINATE.round(p[1])}).toList();
    }



    /**
     * A vehicle's day as the day chart reads it: its passages grouped into the trips it ran, in the order it ran
     * them. Each stop's {@code t} is minutes since the service day's local midnight (past 1440 after midnight); the
     * forecast range is in minutes after the timetable, like the delay.
     */
    static WebJson.VehicleDay vehicleDay(String vehicle, java.time.LocalDate day, List<VehiclePassage> passages) {
        Instant midnight = day.atStartOfDay(Times.LOCAL).toInstant();
        List<WebJson.DayTrip> trips = new ArrayList<>();
        List<WebJson.DayStop> stops = null;
        String tripId = null;
        for (VehiclePassage p : passages) {
            if (!p.tripId().equals(tripId)) {
                tripId = p.tripId();
                stops = new ArrayList<>();
                trips.add(new WebJson.DayTrip(p.tripId(), p.line(), p.headsign(), p.brigade(), stops));
            }
            stops.add(new WebJson.DayStop(p.seq(), p.stopName(), Times.hm(p.scheduled()), Times.hms(p.actual()),
                    Precision.TENTH.round(Times.minutes(midnight, p.actual())), Precision.TENTH.round(p.delayMin()),
                    late(p.scheduled(), p.p10()), late(p.scheduled(), p.p90()), late(p.scheduled(), p.predicted()),
                    hit(p), clock(p.predicted()), clock(p.p10()), clock(p.p90())));
        }
        return new WebJson.VehicleDay(vehicle, day.toString(), trips);
    }

    static WebJson.LineDay lineDay(String line, java.time.LocalDate day,
                                   List<pl.kiedydojade.core.bus.port.FleetHistory.LinePassage> passages) {
        record Run(String brigade, String vehicle) {}
        Map<Run, List<VehiclePassage>> runs = new java.util.LinkedHashMap<>();
        passages.forEach(p -> runs.computeIfAbsent(new Run(p.passage().brigade(), p.vehicle()), k -> new ArrayList<>())
                .add(p.passage()));
        return new WebJson.LineDay(line, day.toString(), runs.entrySet().stream()
                .map(e -> new WebJson.LineRun(e.getKey().brigade(), e.getKey().vehicle(),
                        vehicleDay(e.getKey().vehicle(), day, e.getValue()).trips()))
                .toList());
    }

    private static String clock(Instant t) {
        return t == null ? null : Times.hm(t);
    }

    private static Double late(Instant scheduled, Instant t) {
        return t == null ? null : Precision.TENTH.round(Times.minutes(scheduled, t));
    }

    /** Whether the bus came within the forecast range, to the minute as the trip panel judges it; null without a range. */
    private static Boolean hit(VehiclePassage p) {
        if (p.p10() == null || p.p90() == null) {
            return null;
        }
        var m = java.time.temporal.ChronoUnit.MINUTES;
        Instant came = p.actual().truncatedTo(m);
        return !came.isBefore(p.p10().truncatedTo(m)) && !came.isAfter(p.p90().truncatedTo(m));
    }

    static WebJson.DayVehicles dayVehicles(java.time.LocalDate day, List<pl.kiedydojade.core.bus.port.FleetHistory.DayRun> runs) {
        return new WebJson.DayVehicles(day.toString(), runs.stream()
                .map(r -> new WebJson.DayVehicle(r.line(), r.brigade(), r.vehicle(), Times.hm(r.first()), Times.hm(r.last())))
                .toList());
    }

    private static String zfill(String s, int width) {
        return s.length() >= width ? s : "0".repeat(width - s.length()) + s;
    }
}
