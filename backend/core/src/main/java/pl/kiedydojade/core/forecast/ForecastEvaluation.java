package pl.kiedydojade.core.forecast;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.timetable.TripSchedule;

/**
 * The backtest (PLAN.md, stage 3, "Ewaluacja"): forecasts made for moments in the past, judged against what then
 * happened. The models are {@link Forecaster}s (see {@code core.forecast.forecaster}). For every measured stop of a trip and every horizon h, the models are asked at (actual time - h) about
 * that stop, given only the passages measured by then, and the answer is compared with the actual time.
 *
 * <p>Metrics per model, line and horizon: mean absolute error, mean error (positive: forecast too late), share
 * within ±2 min, share more than 2 min too early (the bus came later than said: a wait) and too late (the bus came
 * earlier than said: a missed bus), and for models with a range how often the actual time fell within p10-p90
 * (about 80% if the range is right) and how wide the range was.
 */
public final class ForecastEvaluation {
    public static final List<Integer> HORIZONS_MIN = List.of(5, 15, 30, 60);
    /** The line of the rows that pool all lines. */
    public static final String ALL_LINES = "*";
    private static final double HIT_MIN = 2;

    /**
     * One row of the report. {@code coverage} and {@code meanWidthMin} are NaN for a model without a range.
     * {@code lowMin} and {@code highMin} are the 10th and 90th percentile of (actual - forecast), in minutes.
     */
    public record Row(String model, String line, int horizonMin, int n, double maeMin, double biasMin,
                      double within2, double tooEarly, double tooLate, double coverage, double meanWidthMin,
                      double lowMin, double highMin) {}

    private final List<Forecaster> models;
    private final List<Integer> horizons;
    private final Map<String, Acc> acc = new LinkedHashMap<>();

    public ForecastEvaluation(List<Forecaster> models) {
        this(models, HORIZONS_MIN);
    }

    public ForecastEvaluation(List<Forecaster> models, List<Integer> horizonsMin) {
        this.models = List.copyOf(models);
        this.horizons = List.copyOf(horizonsMin);
    }

    /** Judges the models on one trip whose stops carry everything that was measured on it. */
    public void add(TripSchedule trip) {
        for (TripSchedule.Stop target : trip.stops()) {
            if (target.actual() == null || target == trip.stops().getFirst()) {
                continue;   // nothing to compare with; the first stop is a departure, not an arrival
            }
            for (int h : horizons) {
                Instant asOf = target.actual().minus(Duration.ofMinutes(h));
                TripSchedule known = asKnownAt(trip, asOf);
                for (Forecaster m : models) {
                    Optional<Forecast> f = m.forecast(known, target.seq(), asOf);
                    if (f.isEmpty()) {
                        continue;
                    }
                    double err = minutes(target.actual(), f.get().at());
                    Acc a = new Acc();
                    a.add(err, f.get(), target.actual());
                    merge(m.version(), trip.line(), h, a);
                    merge(m.version(), ALL_LINES, h, a);
                }
            }
        }
    }

    /** All lines first, then each line; within each, by model in the given order and by horizon. */
    public List<Row> rows() {
        List<Row> out = new ArrayList<>();
        acc.forEach((k, a) -> {
            String[] p = k.split("\\|", 3);
            out.add(a.row(p[0], p[1], Integer.parseInt(p[2])));
        });
        List<String> order = models.stream().map(Forecaster::version).toList();
        out.sort(Comparator.comparing((Row r) -> !r.line().equals(ALL_LINES)).thenComparing(Row::line)
                .thenComparing(r -> order.indexOf(r.model())).thenComparing(Row::horizonMin));
        return out;
    }

    /** The trip as it was known at {@code asOf}: passages measured later are taken away. */
    static TripSchedule asKnownAt(TripSchedule t, Instant asOf) {
        List<TripSchedule.Stop> stops = t.stops().stream().map(s -> s.actual() == null || !s.actual().isAfter(asOf) ? s
                : new TripSchedule.Stop(s.seq(), s.stopId(), s.name(), s.requestStop(), s.lat(), s.lon(), s.scheduled(),
                        null, null, null)).toList();
        return new TripSchedule(t.tripId(), t.line(), t.headsign(), t.directionId(), t.brigade(), stops, t.shape());
    }

    private void merge(String model, String line, int h, Acc a) {
        acc.computeIfAbsent(model + '|' + line + '|' + h, k -> new Acc()).merge(a);
    }

    private static double minutes(Instant from, Instant to) {
        return (to.toEpochMilli() - from.toEpochMilli()) / 60_000.0;
    }

    private static final class Acc {
        int n, early, late, hit, rangeN, covered;
        double sumAbs, sum, widthSum;
        final List<Double> errors = new ArrayList<>();   // forecast - actual

        void add(double err, Forecast f, Instant actual) {
            n++;
            errors.add(err);
            sumAbs += Math.abs(err);
            sum += err;
            if (Math.abs(err) <= HIT_MIN) {
                hit++;
            } else if (err < 0) {
                early++;
            } else {
                late++;
            }
            if (f.p10() != null && f.p90() != null) {
                rangeN++;
                if (!actual.isBefore(f.p10()) && !actual.isAfter(f.p90())) {
                    covered++;
                }
                widthSum += minutes(f.p10(), f.p90());
            }
        }

        void merge(Acc o) {
            n += o.n;
            early += o.early;
            late += o.late;
            hit += o.hit;
            rangeN += o.rangeN;
            covered += o.covered;
            sumAbs += o.sumAbs;
            sum += o.sum;
            widthSum += o.widthSum;
            errors.addAll(o.errors);
        }

        /** The q-th quantile of (actual - forecast), interpolated between neighbours. */
        double quantile(double q) {
            double[] v = errors.stream().mapToDouble(x -> -x).sorted().toArray();
            double pos = q * (v.length - 1);
            int i = (int) Math.floor(pos);
            return i + 1 < v.length ? v[i] + (pos - i) * (v[i + 1] - v[i]) : v[i];
        }

        Row row(String model, String line, int h) {
            return new Row(model, line, h, n, sumAbs / n, sum / n, (double) hit / n, (double) early / n,
                    (double) late / n, rangeN == 0 ? Double.NaN : (double) covered / rangeN,
                    rangeN == 0 ? Double.NaN : widthSum / rangeN, quantile(0.1), quantile(0.9));
        }
    }
}
