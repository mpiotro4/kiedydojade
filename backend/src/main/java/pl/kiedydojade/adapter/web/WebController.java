package pl.kiedydojade.adapter.web;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.config.KiedyProperties;
import pl.kiedydojade.domain.model.AgreementStats;
import pl.kiedydojade.domain.port.FleetHistory;
import pl.kiedydojade.domain.port.Forecaster;
import pl.kiedydojade.domain.port.ObservationStore;
import pl.kiedydojade.domain.tracking.LiveTracking;

/** The two pages and their JSON endpoints. Knows nothing about how data is collected. */
@RestController
class WebController {
    private final LiveTracking tracking;
    private final ObservationStore store;
    private final KiedyProperties props;
    private final Clock clock;
    private final FleetHistory history;
    private final Forecaster forecaster;

    WebController(LiveTracking tracking, ObservationStore store, FleetHistory history, Forecaster forecaster,
                  KiedyProperties props, Clock clock) {
        this.forecaster = forecaster;
        this.tracking = tracking;
        this.store = store;
        this.history = history;
        this.props = props;
        this.clock = clock;
    }

    @GetMapping("/")
    ResponseEntity<Resource> index() {
        return page("static/index.html");
    }

    @GetMapping("/agreement")
    ResponseEntity<Resource> agreementPage() {
        return page("static/agreement.html");
    }

    private static ResponseEntity<Resource> page(String path) {
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(new ClassPathResource(path));
    }

    @GetMapping("/api/live")
    WebJson.LiveSnapshot live() {
        return Presenter.live(tracking.state(), props.lines(), clock.instant(), props.filters().maxAgeS() * 2, props.pollInterval());
    }

    /**
     * The fleet at a chosen moment. {@code time}: ISO date-time, local (Europe/Warsaw) when it has no offset.
     * {@code source}: "recorded" or "schedule"; by default the past is recorded and the future is the schedule.
     */
    @GetMapping("/api/at")
    WebJson.AtSnapshot at(@RequestParam String time, @RequestParam(required = false) String source) {
        Instant at = parseTime(time);
        boolean schedule = "schedule".equals(source) || (source == null && at.isAfter(clock.instant()));
        var buses = schedule ? history.scheduledAt(at) : history.recordedAt(at);
        String note = buses.isEmpty()
                ? (schedule ? "Brak rozkładu zapisanego dla tej chwili." : "Brak zapisanych pozycji w tej chwili.")
                : schedule ? "Rozkład (nie prognoza): pozycje wyliczone z godzin odjazdów, po prostej między przystankami."
                : "Zapisane pozycje; opóźnienie z ostatniego przystanku przed tą chwilą.";
        return Presenter.at(at, schedule ? "schedule" : "recorded", note, buses);
    }

    /**
     * Several moments in one go, for smooth playback: {@code count} fetches of {@link #at} {@code step} seconds
     * apart, starting at {@code time}. Each moment is decided separately: recorded until "now", then the schedule.
     */
    @GetMapping("/api/frames")
    WebJson.Frames frames(@RequestParam String time, @RequestParam(defaultValue = "30") int step,
                          @RequestParam(defaultValue = "40") int count, @RequestParam(required = false) String source) {
        if (step < 5 || step > 600 || count < 1 || count > 120) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "step must be 5-600 s and count 1-120");
        }
        Instant from = parseTime(time), now = clock.instant();
        List<WebJson.Frame> frames = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            Instant t = from.plusSeconds((long) i * step);
            boolean schedule = "schedule".equals(source) || (source == null && t.isAfter(now));
            var buses = schedule ? history.scheduledAt(t) : history.recordedAt(t);
            frames.add(new WebJson.Frame(t.getEpochSecond(), schedule ? "schedule" : "recorded",
                    buses.stream().map(Presenter::atBus).toList()));
        }
        return new WebJson.Frames(step, "Odtwarzanie: pozycje zapisane do chwili obecnej, dalej rozkład (nie prognoza).",
                frames);
    }

    static Instant parseTime(String time) {
        try {
            return OffsetDateTime.parse(time).toInstant();
        } catch (java.time.format.DateTimeParseException e) {
            try {   // <input type="datetime-local"> sends no offset: it is the city's local time
                return java.time.LocalDateTime.parse(time).atZone(pl.kiedydojade.domain.model.Times.LOCAL).toInstant();
            } catch (java.time.format.DateTimeParseException e2) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad time: " + time);
            }
        }
    }

    @GetMapping("/api/map")
    WebJson.Basemap basemap() {
        var b = props.basemap();
        String key = b.cartoApiKey() == null ? "" : b.cartoApiKey().strip();
        var tiles = key.isEmpty() ? b.fallback() : b.keyed();
        return new WebJson.Basemap(tiles.url().replace("{key}", key), tiles.subdomains(), tiles.attribution(),
                key.isEmpty());
    }

    @GetMapping("/api/routes")
    WebJson.Routes routes() {
        var tt = tracking.state().timetable();
        return tt == null ? new WebJson.Routes(List.of()) : Presenter.routes(tt);
    }

    @GetMapping("/api/vehicle/{vehicle}")
    WebJson.VehicleDetail vehicle(@PathVariable String vehicle) {
        return tracking.progress(vehicle).map(Presenter::detail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "vehicle not matched to a trip"));
    }

    /** A stored trip's stops with the passages measured up to {@code time}, for the time selector. */
    @GetMapping("/api/trip")
    WebJson.VehicleDetail trip(@RequestParam("trip_id") String tripId, @RequestParam String time) {
        Instant at = parseTime(time);
        return history.tripAt(tripId, at).map(trip -> Presenter.tripDetail(trip, seq -> {
                    // only stops the bus has not passed yet (by that moment) get a forecast
                    boolean passed = trip.stops().stream().anyMatch(s -> s.seq() == seq && s.actual() != null);
                    return passed ? null : forecaster.forecast(trip, seq, at).orElse(null);
                }))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "trip not stored"));
    }

    @GetMapping("/api/agreement")
    AgreementStats agreement(@RequestParam(required = false) String since) {
        Instant from = since == null || since.isBlank() ? null : OffsetDateTime.parse(since).toInstant();
        return store.agreement(from);
    }
}
