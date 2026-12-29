package pl.kiedydojade.adapter.web.planner;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.adapter.web.Pages;
import pl.kiedydojade.adapter.web.Params;
import pl.kiedydojade.core.planner.routing.Choice;
import pl.kiedydojade.core.planner.service.PlanJson;
import pl.kiedydojade.core.planner.service.PlannerService;
import pl.kiedydojade.domain.enums.TransportMode;

/** The trip planner's page and its JSON; the content comes from {@link PlannerService}. */
@RestController
class PlannerController {
    private static final int MOST_MARGIN_MIN = 30;

    private final PlannerService planner;

    PlannerController(PlannerService planner) {
        this.planner = planner;
    }

    /** {@code /planer}: public; {@code /app}: the same page in the developer's view. */
    @GetMapping({"/planer", "/app"})
    ResponseEntity<Resource> page() {
        return Pages.html("planner.html");
    }

    /** Every stop to choose from; the page searches in the list itself, so it asks once. */
    @GetMapping("/api/plan/stops")
    ResponseEntity<PlanJson.Places> stops() {
        requireTimetable();
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofHours(1))).body(planner.places());
    }

    /**
     * The next connections from {@code from} to {@code to} (ids of {@code /api/plan/stops}) after {@code at}
     * (ISO; local time without an offset; default now). {@code modes}: only by these vehicles ("metro,tram,bus");
     * {@code changes}: at most so many; {@code margin}: minutes in hand at every change.
     */
    @GetMapping("/api/plan")
    PlanJson.Plan plan(@RequestParam String from, @RequestParam String to, @RequestParam(required = false) String at,
                       @RequestParam(required = false) String modes,
                       @RequestParam(defaultValue = "" + Choice.MOST_CHANGES) int changes,
                       @RequestParam(defaultValue = "" + Choice.LEAST_CHANGE_S / 60) int margin) {
        requireTimetable();
        if (from.equals(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pick two different stops");
        }
        if (!planner.knows(from) || !planner.knows(to)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no such stop");
        }
        Instant moment = Params.blank(at) ? null : Params.time(at);
        if (moment != null && !planner.covers(moment)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "no timetable for that day");
        }
        return planner.plan(from, to, moment, choice(modes, changes, margin));
    }

    private static Choice choice(String modes, int changes, int margin) {
        try {
            Set<TransportMode> by = Params.blank(modes) ? Choice.ANY.modes() : Arrays.stream(modes.split(","))
                    .map(m -> TransportMode.valueOf(m.toUpperCase(Locale.ROOT))).collect(Collectors.toSet());
            if (margin < 1 || margin > MOST_MARGIN_MIN) {
                throw new IllegalArgumentException("margin out of range");
            }
            return new Choice(by, changes, margin * 60);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad options", e);
        }
    }

    /**
     * How late the ride due at the stop at {@code scheduled} (epoch seconds) was there on the days before: the median and
     * the extremes.
     */
    @GetMapping("/api/plan/usual")
    PlanJson.Usual usual(@RequestParam String line, @RequestParam String direction, @RequestParam String stop,
                         @RequestParam long scheduled) {
        if (scheduled < 0 || scheduled > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad time");
        }
        return planner.usual(line, direction, stop, Instant.ofEpochSecond(scheduled));
    }

    /** For a moment after the application starts. */
    private void requireTimetable() {
        if (!planner.ready()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "the timetable is being loaded");
        }
    }
}
