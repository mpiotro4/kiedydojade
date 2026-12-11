package pl.kiedydojade.adapter.web;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import pl.kiedydojade.domain.model.FleetBus;
import pl.kiedydojade.domain.model.Forecast;
import pl.kiedydojade.domain.model.MatchStatus;
import pl.kiedydojade.domain.model.Passage;
import pl.kiedydojade.domain.model.Polyline;
import pl.kiedydojade.domain.model.Reading;
import pl.kiedydojade.domain.model.Status;
import pl.kiedydojade.domain.model.StopTime;
import pl.kiedydojade.domain.model.Timetable;
import pl.kiedydojade.domain.model.Times;
import pl.kiedydojade.domain.model.Trip;
import pl.kiedydojade.domain.model.TripSchedule;
import pl.kiedydojade.domain.model.VehicleView;
import pl.kiedydojade.domain.tracking.LiveTracking;
import pl.kiedydojade.domain.tracking.LiveTracking.TripProgress;

/** Domain objects to the JSON the pages read: local display times, rounding, field names. */
final class Presenter {
    private Presenter() {}

    static WebJson.LiveSnapshot live(LiveTracking.State state, List<String> lines, Instant now, double maxAgeS,
                                     java.time.Duration pollInterval) {
        var snap = new WebJson.LiveSnapshot(Times.local(now).format(
                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")), lines, new ArrayList<>(),
                new ArrayList<>(), state.lastPoll() != null ? Times.hms(state.lastPoll()) : null, state.lastError(),
                state.lastPoll() == null ? null : round1(pollInterval.toMillis() / 1000.0 - Times.seconds(state.lastPoll(), now)));
        List<VehicleView> views = state.views().values().stream()
                .sorted(Comparator.comparing((VehicleView v) -> v.reading().line())
                        .thenComparing(v -> zfill(v.reading().brigade(), 4)))
                .toList();
        for (VehicleView v : views) {
            Reading r = v.reading();
            Status st = v.status();
            double age = Times.seconds(r.time(), now);
            if (age > maxAgeS) {
                continue;
            }
            String rtTrip = v.rt() != null ? v.rt().tripId() : null;
            if (st.status() == MatchStatus.UNMATCHED) {
                snap.unmatched().add(new WebJson.UnmatchedVehicle(r.line(), r.brigade(), r.vehicle(), r.lat(), r.lon(),
                        Math.round(age), Times.hms(r.time()), rtTrip, st.reason()));
                continue;
            }
            Trip trip = st.trip();
            Passage lp = st.lastPassage();
            Polyline shape = state.shapes().get(trip.shapeId());
            snap.vehicles().add(new WebJson.MatchedVehicle(r.line(), r.brigade(), r.vehicle(), r.lat(), r.lon(),
                    Math.round(age), Times.hms(r.time()), rtTrip, st.status().code(), st.reason(), trip.tripId(),
                    trip.headsign(), trip.variant(), Times.hm(trip.start()),
                    lp != null ? lp.stop().name() : null,
                    lp != null ? Times.hm(lp.scheduled()) : null,
                    lp != null ? Times.hms(lp.actual()) : null,
                    lp != null ? lp.method().code() : null,
                    st.delayMin() != null ? round1(st.delayMin()) : null, st.delayNote(),
                    v.rt() != null ? v.rt().tripId().equals(trip.tripId()) : null,
                    Math.round(st.distM()), trip.directionId(),
                    shape != null && st.alongM() != null ? Math.round(shape.bearingAt(st.alongM())) : null));
        }
        return snap;
    }

    static WebJson.AtSnapshot at(Instant at, String mode, String note, List<FleetBus> buses) {
        return new WebJson.AtSnapshot(Times.local(at).format(java.time.format.DateTimeFormatter.ofPattern(
                "yyyy-MM-dd HH:mm:ss")), mode, note, buses.stream().map(Presenter::atBus).toList());
    }

    static WebJson.AtBus atBus(FleetBus b) {
        return new WebJson.AtBus(b.line(), b.brigade(), b.vehicle(), b.lat(), b.lon(), Times.hms(b.time()),
                b.tripId(), b.headsign(), b.directionId(), b.status(),
                b.delayMin() == null ? null : round1(b.delayMin()), b.lastStop(),
                b.lastStopScheduled() == null ? null : Times.hm(b.lastStopScheduled()),
                b.lastStopActual() == null ? null : Times.hms(b.lastStopActual()), b.bearing());
    }

    /** A stored trip as the page's trip table; the route line follows the stored shape, or runs straight between the stops without one. */
    static WebJson.VehicleDetail tripDetail(TripSchedule t, java.util.function.IntFunction<Forecast> forecasts) {
        List<WebJson.StopDetail> stops = t.stops().stream().map(s -> new WebJson.StopDetail(s.seq(), s.name(),
                s.requestStop(), s.lat(), s.lon(), Times.hm(s.scheduled()),
                s.actual() == null ? null : Times.hms(s.actual()), methodCode(s.method()),
                s.delayMin() == null ? null : round1(s.delayMin()), forecast(forecasts.apply(s.seq())))).toList();
        return new WebJson.VehicleDetail(t.tripId(), t.line(), t.headsign(), t.directionId(), t.brigade(),
                t.shape().isEmpty() ? t.stops().stream().map(s -> new double[] {round6(s.lat()), round6(s.lon())}).toList()
                        : t.shape().stream().map(p -> new double[] {round6(p[0]), round6(p[1])}).toList(), stops);
    }

    /** The stored code ("dwell") as the pages show it ("postój"). */
    private static String methodCode(String stored) {
        if (stored == null) {
            return null;
        }
        try {
            return pl.kiedydojade.domain.model.PassageMethod.valueOf(stored.toUpperCase(java.util.Locale.ROOT)).code();
        } catch (IllegalArgumentException e) {
            return stored;
        }
    }

    private static WebJson.ForecastJson forecast(Forecast f) {
        return f == null ? null : new WebJson.ForecastJson(Times.hm(f.at()), f.p10() == null ? null : Times.hm(f.p10()),
                f.p90() == null ? null : Times.hm(f.p90()), f.model());
    }

    static WebJson.VehicleDetail detail(TripProgress p) {
        Trip t = p.trip();
        Map<Integer, Passage> passed = new LinkedHashMap<>();
        p.passages().forEach(x -> passed.put(x.index(), x));
        List<WebJson.StopDetail> stops = new ArrayList<>();
        for (int i = 0; i < t.stops().size(); i++) {
            StopTime s = t.stops().get(i);
            Passage x = passed.get(i);
            stops.add(new WebJson.StopDetail(s.seq(), s.name(), s.requestStop(), s.lat(), s.lon(), Times.hm(s.dep()),
                    x != null ? Times.hms(x.actual()) : null, x != null ? x.method().code() : null,
                    x != null ? round1(x.delayMin()) : null, null));   // live trips: no forecast yet
        }
        return new WebJson.VehicleDetail(t.tripId(), t.line(), t.headsign(), t.directionId(), t.brigade(),
                latLons(p.shapes().get(t.shapeId())), stops);
    }

    /**
     * One route per line and direction: the shape most trips use, with its stops. Short or depot variants are
     * left out; they mostly overlap the main route anyway.
     */
    static WebJson.Routes routes(Timetable tt) {
        Map<String, List<Trip>> groups = new TreeMap<>();
        for (Trip t : tt.trips()) {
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
            routes.add(new WebJson.Route(first.line(), first.directionId(), headsign,
                    latLons(tt.shapes().get(shapeId)),
                    first.stops().stream().map(s -> new WebJson.RouteStop(s.name(), s.lat(), s.lon(), s.requestStop()))
                            .toList()));
        }
        return new WebJson.Routes(routes);
    }

    private static List<double[]> latLons(Polyline shape) {
        if (shape == null) {
            return List.of();
        }
        return shape.latLons().stream().map(p -> new double[] {round6(p[0]), round6(p[1])}).toList();
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static double round6(double v) {
        return Math.round(v * 1e6) / 1e6;
    }

    private static String zfill(String s, int width) {
        return s.length() >= width ? s : "0".repeat(width - s.length()) + s;
    }
}
