package pl.kiedydojade.core.forecast.forecaster;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import pl.kiedydojade.core.forecast.SegmentBaseline;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.core.forecast.port.SegmentHistory;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.forecast.ForecastSettings;
import pl.kiedydojade.domain.forecast.SegmentStats;
import pl.kiedydojade.domain.forecast.SegmentTraversal;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.timetable.TripSchedule;

/**
 * The segment model (PLAN.md, stage 3, "Model odcinków"). The trip is a path of road segments, each between two
 * consecutive stops. From the last stop the bus passed (or from its first departure), the forecast adds up each
 * segment's typical crossing time: the median of what buses of every collected line measured on it, on earlier days,
 * for that kind of day and half hour. The segments the bus is about to reach also get the live excess: how much
 * slower or faster than typical the buses that just crossed them were, weighted less the further ahead the segment
 * is. A segment without enough history takes its time from the timetable. A bus ahead of the timetable waits at a
 * stop until the scheduled departure, and no stop it has not passed by {@code asOf} is forecast before {@code asOf}.
 *
 * <p>The range (p10 to p90) adds up the segments' spreads as if they were independent, which is too narrow: delays on
 * neighbouring segments go together. So it is widened to at least the error the backtest measured for a forecast
 * that far ahead ({@link ForecastSettings#errorBands()}), when those are configured.
 *
 * <p>Uses only what was known at {@code asOf}: history from the days before its day, live crossings up to it.
 */
public final class SegmentForecaster implements Forecaster {
    public static final String VERSION = "segments-v1";

    private static final System.Logger LOG = System.getLogger(SegmentForecaster.class.getName());
    private static final int DAYS_CACHED = 2;   // a baseline is large (every segment x day group x half hour) and barely differs from day to day
    private static final int TRIPS_CACHED = 512;
    /** A live crossing more than this many times slower (or less than this fraction) than typical is clipped. */
    private static final double MAX_SLOWER = 3.0;
    private static final double MIN_FASTER = 0.5;
    /** The timetable's own time for a segment without history, with this relative spread either side. */
    private static final double TIMETABLE_SPREAD = 0.2;

    private final SegmentHistory history;
    private final ForecastSettings settings;
    private final Map<LocalDate, SegmentBaseline> days = lru(DAYS_CACHED);
    private final Object loading = new Object();   // one baseline is built at a time; cached ones are read meanwhile
    private final Map<LocalDate, String> dayGroups = lru(16);
    private final Map<TripKey, Map<Integer, Forecast>> trips = lru(TRIPS_CACHED);
    private final Object liveLock = new Object();
    private Instant liveAsOf;
    private Map<String, Double> liveExcess = Map.of();

    public SegmentForecaster(SegmentHistory history, ForecastSettings settings) {
        this.history = history;
        this.settings = settings;
    }

    @Override
    public String version() {
        return VERSION;
    }

    @Override
    public Optional<Forecast> forecast(TripSchedule trip, int stopSeq, Instant asOf) {
        try {
            return Optional.ofNullable(forecastTrip(trip, asOf).get(stopSeq));
        } catch (RuntimeException e) {
            // a forecast is an extra: a failed query must not take the page down with it
            // the trip id can come from a request: without line breaks it cannot forge log lines
            String tripId = trip.tripId().replace("\r", "").replace("\n", "");
            LOG.log(System.Logger.Level.WARNING, "forecast failed for trip " + tripId + " at " + asOf, e);
            return Optional.empty();
        }
    }

    @Override
    public void prepare(Instant at) {
        baseline(Times.local(at).toLocalDate());
    }

    /**
     * Every stop of the trip that the bus has not passed by {@code asOf}, by GTFS sequence. The pages ask stop by
     * stop with the same trip and moment, so the whole trip is computed once and kept.
     */
    Map<Integer, Forecast> forecastTrip(TripSchedule trip, Instant asOf) {
        var key = new TripKey(trip.tripId(), asOf, trip.stops().stream().map(TripSchedule.Stop::actual).toList());
        synchronized (trips) {
            var cached = trips.get(key);
            if (cached != null) {
                return cached;
            }
        }
        Map<Integer, Forecast> out = compute(trip, asOf);
        synchronized (trips) {
            trips.put(key, out);
        }
        return out;
    }

    private Map<Integer, Forecast> compute(TripSchedule trip, Instant asOf) {
        List<TripSchedule.Stop> stops = trip.stops();
        int passed = -1;
        for (int i = 0; i < stops.size(); i++) {
            Instant actual = stops.get(i).actual();
            if (actual != null && !actual.isAfter(asOf)) {
                passed = i;
            }
        }
        if (stops.isEmpty() || passed == stops.size() - 1) {
            return Map.of();
        }
        Day day = day(Times.local(asOf).toLocalDate());
        Map<String, Double> live = live(asOf, day);
        double now = seconds(asOf);

        Map<Integer, Forecast> out = new HashMap<>();
        Estimate e;
        if (passed >= 0) {
            e = new Estimate(seconds(stops.get(passed).actual()), 0, 0);
        } else {
            // not on its way yet: it leaves the first stop on time, or now if that time is gone
            e = new Estimate(Math.max(now, seconds(stops.getFirst().scheduled())), 0, 0);
            out.put(stops.getFirst().seq(), widened(e, now).forecast());
            passed = 0;
        }
        for (int i = passed + 1; i < stops.size(); i++) {
            TripSchedule.Stop a = stops.get(i - 1);
            TripSchedule.Stop b = stops.get(i);
            e = e.plus(segment(a, b, e.at(), now, day, live));
            e = e.atLeast(now);   // not passed by asOf, so not before it
            if (settings.holdEarly() && i < stops.size() - 1) {
                e = e.atLeast(seconds(b.scheduled()));
            }
            out.put(b.seq(), widened(e, now).forecast());
        }
        return out;
    }

    /** The estimate with its range at least as wide as the backtest's error at this lead time (the running sum is left alone). */
    private Estimate widened(Estimate e, double now) {
        var band = settings.bandAt(Math.max(0, e.at() - now) / 60);
        if (band == null) {
            return e;
        }
        return new Estimate(e.at(), Math.max(e.below(), -band.lowMin() * 60), Math.max(e.above(), band.highMin() * 60));
    }

    /** The time to cross a -> b starting at {@code start} (epoch seconds), with its spread below and above. */
    private Estimate segment(TripSchedule.Stop a, TripSchedule.Stop b, double start, double now, Day day,
                             Map<String, Double> live) {
        Optional<SegmentStats> typical = day.baseline().lookup(a.stopId(), b.stopId(), day.dayGroup(), instant(start));
        if (typical.isEmpty()) {
            double s = Math.max(0, seconds(b.scheduled()) - seconds(a.scheduled()));
            return new Estimate(s, s * TIMETABLE_SPREAD, s * TIMETABLE_SPREAD);
        }
        SegmentStats st = typical.get();
        double s = st.medianS();
        Double excess = live.get(segmentKey(a.stopId(), b.stopId()));
        if (excess != null) {
            double minutesAhead = Math.max(0, start - now) / 60;
            s = Math.max(s * MIN_FASTER, s + Math.exp(-minutesAhead / settings.horizonTauMin()) * excess);
        }
        return new Estimate(s, Math.max(0, st.medianS() - st.p10S()), Math.max(0, st.p90S() - st.medianS()));
    }

    /**
     * Typical times from the days before {@code d}, and which kind of day {@code d} is. The kind is asked only when a
     * forecast is made: a day prepared ahead may not have its timetable yet.
     */
    private Day day(LocalDate d) {
        SegmentBaseline baseline = baseline(d);
        synchronized (dayGroups) {
            return new Day(baseline, dayGroups.computeIfAbsent(d, x -> SegmentBaseline.dayGroup(history.dayType(x), x)));
        }
    }

    /** Built from the database once per day: a long query. */
    private SegmentBaseline baseline(LocalDate d) {
        synchronized (days) {
            SegmentBaseline cached = days.get(d);
            if (cached != null) {
                return cached;
            }
        }
        synchronized (loading) {
            synchronized (days) {
                SegmentBaseline cached = days.get(d);
                if (cached != null) {
                    return cached;
                }
                while (days.size() >= DAYS_CACHED) {   // make room first: old and new baseline must not coexist in memory
                    var eldest = days.keySet().iterator();
                    eldest.next();
                    eldest.remove();
                }
            }
            var builder = new SegmentBaseline.Builder(settings.minCrossings());
            history.forEachTypicalTime(d.minusDays(settings.historyDays()), d, builder::add);
            SegmentBaseline built = builder.build();
            synchronized (days) {
                days.put(d, built);
            }
            return built;
        }
    }

    /**
     * Per segment, how many seconds slower than typical (negative: faster) the buses that crossed it in the last
     * {@code liveWindowMin} were, the latest weighing most.
     */
    private Map<String, Double> live(Instant asOf, Day day) {
        synchronized (liveLock) {
            if (asOf.equals(liveAsOf)) {
                return liveExcess;
            }
            Instant from = asOf.minus(Times.minutes(settings.liveWindowMin()));
            Map<String, double[]> sums = new HashMap<>();   // weighted excess, weight
            for (SegmentTraversal c : history.crossings(from, asOf)) {
                var typical = day.baseline().lookup(c.fromStop(), c.toStop(), day.dayGroup(), c.startedAt());
                if (typical.isEmpty()) {
                    continue;
                }
                double median = typical.get().medianS();
                double travel = Math.clamp(c.travelS(), median * MIN_FASTER, median * MAX_SLOWER);
                double w = Math.exp(-Times.minutes(c.endedAt(), asOf) / settings.liveAgeTauMin());
                double[] acc = sums.computeIfAbsent(segmentKey(c.fromStop(), c.toStop()), k -> new double[2]);
                acc[0] += w * (travel - median);
                acc[1] += w;
            }
            Map<String, Double> out = new HashMap<>();
            sums.forEach((k, acc) -> {
                if (acc[1] > 0) {
                    out.put(k, acc[0] / acc[1]);
                }
            });
            liveAsOf = asOf;
            liveExcess = out;
            return out;
        }
    }

    private static String segmentKey(String from, String to) {
        return from + '>' + to;
    }

    private static double seconds(Instant t) {
        return t.toEpochMilli() / 1000.0;
    }

    private static Instant instant(double seconds) {
        return Instant.ofEpochMilli(Math.round(seconds * 1000));
    }

    private static <K, V> Map<K, V> lru(int max) {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > max;
            }
        };
    }

    private record Day(SegmentBaseline baseline, String dayGroup) {}

    /** {@code actuals}: per stop, null where not passed; the same trip at the same moment can differ in them. */
    private record TripKey(String tripId, Instant asOf, List<Instant> actuals) {}

    /** A moment (or a duration) in seconds with the spread of its 10th and 90th percentile below and above it. */
    private record Estimate(double at, double below, double above) {
        Estimate plus(Estimate d) {
            return new Estimate(at + d.at, Math.hypot(below, d.below), Math.hypot(above, d.above));
        }

        /** Not before {@code floor}: the estimate and both ends of the range move up to it. */
        Estimate atLeast(double floor) {
            double mid = Math.max(at, floor);
            double low = Math.max(at - below, floor);
            double high = Math.max(at + above, floor);
            return new Estimate(mid, mid - low, high - mid);
        }

        Forecast forecast() {
            return new Forecast(instant(at), instant(at - below), instant(at + above), VERSION);
        }
    }
}
