package pl.kiedydojade.core;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import pl.kiedydojade.config.KiedyProperties;
import pl.kiedydojade.domain.model.Forecast;
import pl.kiedydojade.domain.model.PassageMethod;
import pl.kiedydojade.domain.model.ScheduleView;
import pl.kiedydojade.domain.model.Times;
import pl.kiedydojade.domain.model.TripSchedule;
import pl.kiedydojade.domain.port.FleetHistory;
import pl.kiedydojade.domain.port.Forecaster;
import pl.kiedydojade.domain.port.TimetableView;

/** What the timetable page ("Rozkład jazdy") shows: a board of one line, direction and stop for a chosen day and time. */
@Service
public class ScheduleService {
    /** Forecasts are asked only for trips about to arrive: from a few minutes ago to this far ahead. */
    private static final long FORECAST_AHEAD_S = 3 * 3600;
    private static final long FORECAST_BEHIND_S = 5 * 60;

    private final TimetableView view;
    private final FleetHistory history;
    private final Forecaster forecaster;
    private final KiedyProperties props;
    private final Clock clock;

    public ScheduleService(TimetableView view, FleetHistory history, Forecaster forecaster, KiedyProperties props,
                           Clock clock) {
        this.view = view;
        this.history = history;
        this.forecaster = forecaster;
        this.props = props;
        this.clock = clock;
    }

    /** The line asked for, or the first collected one when none is given. */
    public String lineOrDefault(String line) {
        return line == null || line.isBlank() ? props.lines().getFirst() : line;
    }

    public boolean collects(String line) {
        return props.lines().contains(line);
    }

    /** {@code day}: {@code null} for today. */
    public ScheduleJson.Options options(String line, LocalDate day) {
        LocalDate d = day == null ? today() : day;
        var directions = view.directions(line, d).stream().map(dir -> new ScheduleJson.DirectionOption(dir.id(),
                dir.headsign(), dir.stops().stream().map(s -> new ScheduleJson.StopOption(s.stopId(), s.name())).toList()))
                .toList();
        return new ScheduleJson.Options(props.lines(), line, d.toString(), directions);
    }

    /** {@code at}: the chosen moment, {@code null} for now. Its date picks the day. */
    public ScheduleJson.Schedule schedule(String line, String direction, String stop, Instant at) {
        Instant moment = at == null ? clock.instant() : at;
        LocalDate day = Times.local(moment).toLocalDate();
        List<ScheduleView.Arrival> arrivals = view.arrivals(line, direction, stop, day);
        String stopName = view.directions(line, day).stream().filter(d -> d.id().equals(direction))
                .flatMap(d -> d.stops().stream()).filter(s -> s.stopId().equals(stop)).map(ScheduleView.Stop::name)
                .findFirst().orElse(stop);
        String headsign = arrivals.isEmpty() ? "" : arrivals.getFirst().headsign();

        Map<String, TripSchedule> trips = new HashMap<>();   // loaded only for rows that get a forecast
        List<ScheduleJson.Row> rows = new ArrayList<>();
        int next = -1;
        double sum = 0, max = Double.NEGATIVE_INFINITY;
        int measured = 0;
        for (var a : arrivals) {
            if (next < 0 && !a.scheduled().isBefore(moment)) {
                next = rows.size();
            }
            Forecast f = null;
            double ahead = Times.seconds(moment, a.scheduled());
            if (a.actual() == null && ahead >= -FORECAST_BEHIND_S && ahead <= FORECAST_AHEAD_S) {
                TripSchedule trip = trips.computeIfAbsent(a.tripId(), id -> history.tripAt(id, moment).orElse(null));
                f = trip == null ? null : forecaster.forecast(trip, a.seq(), moment).orElse(null);
            }
            if (a.delayMin() != null) {
                measured++;
                sum += a.delayMin();
                max = Math.max(max, a.delayMin());
            }
            long offset = java.time.temporal.ChronoUnit.DAYS.between(day, Times.local(a.scheduled()).toLocalDate());
            rows.add(new ScheduleJson.Row(a.tripId(), a.brigade(), a.headsign(), a.variant(), Times.hm(a.scheduled()),
                    (int) offset, a.scheduled().getEpochSecond(), a.actual() == null ? null : Times.hms(a.actual()),
                    a.delayMin() == null ? null : round1(a.delayMin()), a.method() == null ? null : method(a.method()),
                    forecast(f)));
        }
        var summary = new ScheduleJson.Summary(rows.size(), measured, measured == 0 ? null : round1(sum / measured),
                measured == 0 ? null : round1(max));
        return new ScheduleJson.Schedule(Times.local(moment).format(java.time.format.DateTimeFormatter
                .ofPattern("yyyy-MM-dd'T'HH:mm")), day.toString(),
                day.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.forLanguageTag("pl")), line, direction, headsign,
                stop, stopName, next < 0 ? rows.size() : next, summary, rows);
    }

    private LocalDate today() {
        return Times.local(clock.instant()).toLocalDate();
    }

    /** The stored code ("dwell") as the page shows it ("postój"). */
    private static String method(String stored) {
        try {
            return PassageMethod.valueOf(stored.toUpperCase(Locale.ROOT)).code();
        } catch (IllegalArgumentException e) {
            return stored;
        }
    }

    private static WebJson.ForecastJson forecast(Forecast f) {
        return f == null ? null : new WebJson.ForecastJson(Times.hm(f.at()), f.p10() == null ? null : Times.hm(f.p10()),
                f.p90() == null ? null : Times.hm(f.p90()), f.model());
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
