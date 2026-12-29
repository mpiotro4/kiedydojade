package pl.kiedydojade.adapter.web.bus;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.adapter.web.Pages;
import pl.kiedydojade.adapter.web.Params;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.bus.service.AgreementService;
import pl.kiedydojade.core.bus.service.FleetService;
import pl.kiedydojade.core.map.service.MapService;
import pl.kiedydojade.core.bus.service.WebJson;
import pl.kiedydojade.domain.bus.AgreementStats;
import pl.kiedydojade.domain.enums.Language;

/** The two pages and their JSON endpoints; the content comes from the services. */
@RestController
class WebController {
    private final FleetService fleet;
    private final MapService map;
    private final AgreementService agreement;
    private final int maxFrames;

    WebController(FleetService fleet, MapService map, AgreementService agreement, KiedyProperties props) {
        this.fleet = fleet;
        this.map = map;
        this.agreement = agreement;
        this.maxFrames = props.web().maxFrames();
    }

    /** The public page: only the live map. Everything except it and what it asks for is behind a password (deploy/Caddyfile). */
    @GetMapping("/")
    ResponseEntity<Resource> publicMap() {
        return Pages.html("map.html");
    }

    /** The developer's live map, with the tables and the time selector. */
    @GetMapping("/dev")
    ResponseEntity<Resource> index() {
        return Pages.html("index.html");
    }

    /** One bus's delay over its whole day, across its trips. */
    @GetMapping({"/autobus", "/dev/autobus"})
    ResponseEntity<Resource> busPage() {
        return Pages.html("bus.html");
    }

    @GetMapping({"/o-projekcie", "/dev/o-projekcie"})
    ResponseEntity<Resource> about() {
        return Pages.html("about.html");
    }

    @GetMapping({"/polityka-prywatnosci", "/dev/polityka-prywatnosci"})
    ResponseEntity<Resource> privacy() {
        return Pages.html("privacy.html");
    }

    @GetMapping("/agreement")
    ResponseEntity<Resource> agreementPage() {
        return Pages.html("agreement.html");
    }

    @GetMapping("/api/live")
    WebJson.LiveSnapshot live(@RequestHeader(name = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return fleet.live(Language.fromHeader(acceptLanguage));
    }

    /**
     * The fleet at a chosen moment. {@code time}: ISO date-time, local (Europe/Warsaw) when it has no offset.
     * {@code source}: "recorded" or "schedule"; by default the past is recorded and the future is the schedule.
     */
    @GetMapping("/api/at")
    WebJson.AtSnapshot at(@RequestParam String time, @RequestParam(required = false) String source,
                          @RequestHeader(name = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return fleet.at(Params.time(time), source, Language.fromHeader(acceptLanguage));
    }

    /**
     * Several moments in one go, for smooth playback: {@code count} fetches of {@link #at} {@code step} seconds
     * apart, starting at {@code time}. Each moment is decided separately: recorded until "now", then the schedule.
     */
    @GetMapping("/api/frames")
    WebJson.Frames frames(@RequestParam String time, @RequestParam(defaultValue = "30") int step,
                          @RequestParam(defaultValue = "40") int count, @RequestParam(required = false) String source,
                          @RequestHeader(name = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        if (step < 5 || step > 600 || count < 1 || count > maxFrames) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "step must be 5-600 s and count 1-" + maxFrames);
        }
        return fleet.frames(Params.time(time), step, count, source, Language.fromHeader(acceptLanguage));
    }

    @GetMapping("/api/map")
    WebJson.Basemap basemap() {
        return map.basemap();
    }

    /** The routes to draw. {@code lines}: comma-separated, only these; without it all lines (megabytes). */
    @GetMapping("/api/routes")
    WebJson.Routes routes(@RequestParam(required = false) List<String> lines) {
        return fleet.routes(lines);
    }

    @GetMapping("/api/vehicle/{vehicle}")
    WebJson.VehicleDetail vehicle(@PathVariable String vehicle, @RequestHeader(name = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return fleet.vehicle(vehicle, Language.fromHeader(acceptLanguage))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "vehicle not matched to a trip"));
    }

    /** Every trip the vehicle ran on a service day ({@code date}: YYYY-MM-DD, by default today), stop by stop. */
    @GetMapping("/api/vehicle/{vehicle}/day")
    WebJson.VehicleDay vehicleDay(@PathVariable String vehicle, @RequestParam(required = false) String date) {
        return fleet.vehicleDay(vehicle, Params.blank(date) ? null : Params.date(date));
    }

    /** Every brigade of a line through a service day, for the day chart's overview. */
    @GetMapping("/api/line/{line}/day")
    WebJson.LineDay lineDay(@PathVariable String line, @RequestParam(required = false) String date) {
        return fleet.lineDay(line, Params.blank(date) ? null : Params.date(date));
    }

    /** The vehicles measured on a service day, with their lines, for the day chart's picker. */
    @GetMapping("/api/vehicles")
    WebJson.DayVehicles vehicles(@RequestParam(required = false) String date) {
        return fleet.vehiclesOn(Params.blank(date) ? null : Params.date(date));
    }

    /** A stored trip's stops with the passages measured up to {@code time}, for the time selector (public). */
    @GetMapping("/api/trip")
    WebJson.VehicleDetail trip(@RequestParam("trip_id") String tripId, @RequestParam String time,
                               @RequestHeader(name = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return storedTrip(tripId, time, false, acceptLanguage);
    }

    /** The same with a forecast for any date, for the developer's view (behind the password). */
    @GetMapping("/api/dev/trip")
    WebJson.VehicleDetail devTrip(@RequestParam("trip_id") String tripId, @RequestParam String time,
                                  @RequestHeader(name = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return storedTrip(tripId, time, true, acceptLanguage);
    }

    private WebJson.VehicleDetail storedTrip(String tripId, String time, boolean anyDay, String acceptLanguage) {
        return fleet.trip(tripId, Params.time(time), anyDay, Language.fromHeader(acceptLanguage))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "trip not stored"));
    }

    @GetMapping("/api/agreement")
    AgreementStats agreement(@RequestParam(required = false) String since) {
        Instant from = Params.blank(since) ? null : OffsetDateTime.parse(since).toInstant();
        return agreement.agreement(from);
    }
}
