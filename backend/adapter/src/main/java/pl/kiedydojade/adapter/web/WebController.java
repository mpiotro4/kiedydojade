package pl.kiedydojade.adapter.web;

import java.time.Instant;
import java.time.OffsetDateTime;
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
import pl.kiedydojade.core.service.AgreementService;
import pl.kiedydojade.core.service.FleetService;
import pl.kiedydojade.core.service.MapService;
import pl.kiedydojade.core.service.WebJson;
import pl.kiedydojade.domain.AgreementStats;

/** The two pages and their JSON endpoints; the content comes from the services. */
@RestController
class WebController {
    private final FleetService fleet;
    private final MapService map;
    private final AgreementService agreement;

    WebController(FleetService fleet, MapService map, AgreementService agreement) {
        this.fleet = fleet;
        this.map = map;
        this.agreement = agreement;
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
        return fleet.live();
    }

    /**
     * The fleet at a chosen moment. {@code time}: ISO date-time, local (Europe/Warsaw) when it has no offset.
     * {@code source}: "recorded" or "schedule"; by default the past is recorded and the future is the schedule.
     */
    @GetMapping("/api/at")
    WebJson.AtSnapshot at(@RequestParam String time, @RequestParam(required = false) String source) {
        return fleet.at(Params.time(time), source);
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
        return fleet.frames(Params.time(time), step, count, source);
    }

    @GetMapping("/api/map")
    WebJson.Basemap basemap() {
        return map.basemap();
    }

    @GetMapping("/api/routes")
    WebJson.Routes routes() {
        return fleet.routes();
    }

    @GetMapping("/api/vehicle/{vehicle}")
    WebJson.VehicleDetail vehicle(@PathVariable String vehicle) {
        return fleet.vehicle(vehicle)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "vehicle not matched to a trip"));
    }

    /** A stored trip's stops with the passages measured up to {@code time}, for the time selector. */
    @GetMapping("/api/trip")
    WebJson.VehicleDetail trip(@RequestParam("trip_id") String tripId, @RequestParam String time) {
        return fleet.trip(tripId, Params.time(time))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "trip not stored"));
    }

    @GetMapping("/api/agreement")
    AgreementStats agreement(@RequestParam(required = false) String since) {
        Instant from = Params.blank(since) ? null : OffsetDateTime.parse(since).toInstant();
        return agreement.agreement(from);
    }
}
