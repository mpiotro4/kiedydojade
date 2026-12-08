package pl.kiedydojade.adapter.web;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.config.KiedyProperties;
import pl.kiedydojade.domain.model.Forecast;
import pl.kiedydojade.domain.model.PassageMethod;
import pl.kiedydojade.domain.model.ScheduleView;
import pl.kiedydojade.domain.model.Times;
import pl.kiedydojade.domain.model.TripSchedule;
import pl.kiedydojade.domain.port.FleetHistory;
import pl.kiedydojade.domain.port.Forecaster;
import pl.kiedydojade.domain.port.TimetableView;

/** The timetable page ("Rozkład jazdy"): a board of one line, direction and stop for a chosen day and time. */
@RestController
class ScheduleController {
    /** Forecasts are asked only for trips about to arrive: from a few minutes ago to this far ahead. */
    private static final long FORECAST_AHEAD_S = 3 * 3600;
    private static final long FORECAST_BEHIND_S = 5 * 60;

    private final TimetableView view;
    private final FleetHistory history;
    private final Forecaster forecaster;
    private final KiedyProperties props;
    private final Clock clock;

    ScheduleController(TimetableView view, FleetHistory history, Forecaster forecaster, KiedyProperties props,
                       Clock clock) {
        this.view = view;
        this.history = history;
        this.forecaster = forecaster;
        this.props = props;
        this.clock = clock;
    }

    @GetMapping("/rozklad")
    ResponseEntity<Resource> page() {
        return ResponseEntity.ok().contentType(new MediaType("text", "html", java.nio.charset.StandardCharsets.UTF_8)).body(new ClassPathResource("static/schedule.html"));
    }

    @GetMapping("/api/schedule/options")
    ScheduleJson.Options options(@RequestParam(required = false) String line,
                                 @RequestParam(required = false) String date) {
        String l = line == null || line.isBlank() ? props.lines().getFirst() : line;
        requireLine(l);
        LocalDate day = date == null || date.isBlank() ? today() : parseDate(date);
        var directions = view.directions(l, day).stream().map(d -> new ScheduleJson.DirectionOption(d.id(), d.headsign(),
                d.stops().stream().map(s -> new ScheduleJson.StopOption(s.stopId(), s.name())).toList())).toList();
        return new ScheduleJson.Options(props.lines(), l, day.toString(), directions);
    }

    /** {@code at}: the chosen moment (ISO; local time without an offset), default now. Its date picks the day. */
    @GetMapping("/api/schedule")
    ScheduleJson.Schedule schedule(@RequestParam(required = false) String line, @RequestParam String direction,
                                   @RequestParam String stop, @RequestParam(required = false) String at) {
        String l = line == null || line.isBlank() ? props.lines().getFirst() : line;
        requireLine(l);
        Instant moment = at == null || at.isBlank() ? clock.instant() : WebController.parseTime(at);
        LocalDate day = Times.local(moment).toLocalDate();
        List<ScheduleView.Arrival> arrivals = view.arrivals(l, direction, stop, day);
        String stopName = view.directions(l, day).stream().filter(d -> d.id().equals(direction))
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
                    a.first() ? null : Times.hm(a.arrives()), a.last() ? null : Times.hm(a.departs()),
                    (int) offset, a.scheduled().getEpochSecond(), a.actual() == null ? null : Times.hms(a.actual()),
                    a.delayMin() == null ? null : round1(a.delayMin()), a.method() == null ? null : method(a.method()),
                    forecast(f)));
        }
        var summary = new ScheduleJson.Summary(rows.size(), measured, measured == 0 ? null : round1(sum / measured),
                measured == 0 ? null : round1(max));
        return new ScheduleJson.Schedule(Times.local(moment).format(java.time.format.DateTimeFormatter
                .ofPattern("yyyy-MM-dd'T'HH:mm")), day.toString(),
                day.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.forLanguageTag("pl")), l, direction, headsign,
                stop, stopName, next < 0 ? rows.size() : next, summary, rows);
    }

    private LocalDate today() {
        return Times.local(clock.instant()).toLocalDate();
    }

    private static LocalDate parseDate(String date) {
        try {
            return LocalDate.parse(date);
        } catch (java.time.format.DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad date: " + date);
        }
    }

    private void requireLine(String line) {
        if (!props.lines().contains(line)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "line not collected: " + line);
        }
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
