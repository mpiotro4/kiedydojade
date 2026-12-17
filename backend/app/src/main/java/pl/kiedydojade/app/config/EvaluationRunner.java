package pl.kiedydojade.app.config;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import pl.kiedydojade.core.forecast.ForecastEvaluation;
import pl.kiedydojade.core.forecast.PreloadedSegmentHistory;
import pl.kiedydojade.core.forecast.forecaster.NaiveForecaster;
import pl.kiedydojade.core.forecast.forecaster.SegmentForecaster;
import pl.kiedydojade.core.forecast.forecaster.TimetableForecaster;
import pl.kiedydojade.core.forecast.port.MeasuredTrips;
import pl.kiedydojade.core.forecast.port.SegmentHistory;
import pl.kiedydojade.domain.forecast.ForecastSettings;
import pl.kiedydojade.domain.forecast.SegmentStats;
import pl.kiedydojade.domain.forecast.SegmentTraversal;
import pl.kiedydojade.domain.time.Times;

/** Goes through the requested days, judges the segment model against the timetable and the naive forecast, logs the report. */
final class EvaluationRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(EvaluationRunner.class);

    private final MeasuredTrips trips;
    private final SegmentHistory history;
    private final ForecastSettings settings;
    private final LocalDate from, to;
    private final List<String> lines;
    private List<ForecastEvaluation.Row> rows = List.of();

    EvaluationRunner(MeasuredTrips trips, SegmentHistory history, ForecastSettings settings, LocalDate from,
                     LocalDate to, List<String> lines) {
        this.trips = trips;
        this.history = history;
        this.settings = settings;
        this.from = from;
        this.to = to;
        this.lines = lines;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("kiedy.evaluate.to is before kiedy.evaluate.from");
        }
        log.info("Forecast backtest {} .. {}, lines: {}, settings: {}", from, to, lines.isEmpty() ? "all" : lines, settings);
        // one forecaster for the run (it caches typical times per day); each day's crossings are read once, up front
        var timetable = new TimetableForecaster();
        var keepDelay = new NaiveForecaster();   // the same naive model the planner shows
        var preload = new SwitchingHistory();
        var segments = new SegmentForecaster(preload, settings);
        var eval = new ForecastEvaluation(List.of(timetable, keepDelay, segments));
        int total = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            Instant start = d.atStartOfDay(Times.LOCAL).toInstant().minus(Duration.ofHours(2));
            Instant end = d.plusDays(1).atStartOfDay(Times.LOCAL).toInstant().plus(Duration.ofHours(4));
            preload.use(new PreloadedSegmentHistory(history, start, end));
            var dayTrips = trips.ofDay(d).stream().filter(t -> lines.isEmpty() || lines.contains(t.line())).toList();
            dayTrips.forEach(eval::add);
            total += dayTrips.size();
            log.info("{}: {} trips with measured stops", d, dayTrips.size());
        }
        rows = eval.rows();
        log.info("Backtest over {} trips. Error = forecast - actual, in minutes; early: forecast more than 2 min "
                + "before the bus came (a wait), late: more than 2 min after it (a missed bus); p10-p90: share of "
                + "actual times within the range (right if about 80%).\n{}", total, table(rows));
    }

    List<ForecastEvaluation.Row> rows() {
        return rows;
    }

    static String table(List<ForecastEvaluation.Row> rows) {
        var sb = new StringBuilder(String.format(Locale.ROOT, "%-19s %-5s %4s %8s %6s %6s %6s %6s %6s %8s %7s%n",
                "model", "line", "h", "n", "MAE", "bias", "±2min", "early", "late", "p10-p90", "width"));
        for (var r : rows) {
            sb.append(String.format(Locale.ROOT, "%-19s %-5s %4d %8d %6.2f %6.2f %5.0f%% %5.0f%% %5.0f%% %s %s%n",
                    r.model(), r.line(), r.horizonMin(), r.n(), r.maeMin(), r.biasMin(), 100 * r.within2(),
                    100 * r.tooEarly(), 100 * r.tooLate(),
                    Double.isNaN(r.coverage()) ? "       -" : String.format(Locale.ROOT, "%7.0f%%", 100 * r.coverage()),
                    Double.isNaN(r.meanWidthMin()) ? "      -" : String.format(Locale.ROOT, "%7.1f", r.meanWidthMin())));
        }
        return sb.toString();
    }

    /** Lets one forecaster (and its per-day cache of typical times) read each day's preloaded crossings in turn. */
    private static final class SwitchingHistory implements SegmentHistory {
        private SegmentHistory current;

        void use(SegmentHistory h) {
            current = h;
        }

        @Override
        public List<SegmentStats> typicalTimes(LocalDate a, LocalDate b) {
            return current.typicalTimes(a, b);
        }

        @Override
        public List<SegmentTraversal> crossings(Instant a, Instant b) {
            return current.crossings(a, b);
        }

        @Override
        public Optional<String> dayType(LocalDate day) {
            return current.dayType(day);
        }
    }
}
