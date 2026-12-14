package pl.kiedydojade.adapter.web;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.kiedydojade.domain.model.AgreementStats;

/** The live map and agreement pages and their JSON endpoints. */
@RestController
class WebController {
    private final WebService service;

    WebController(WebService service) {
        this.service = service;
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
        return service.live();
    }

    /**
     * The fleet at a chosen moment. {@code time}: ISO date-time, local (Europe/Warsaw) when it has no offset.
     * {@code source}: "recorded" or "schedule"; by default the past is recorded and the future is the schedule.
     */
    @GetMapping("/api/at")
    WebJson.AtSnapshot at(@RequestParam String time, @RequestParam(required = false) String source) {
        return service.at(time, source);
    }

    /** Several moments in one go, for smooth playback: {@code count} frames {@code step} seconds apart. */
    @GetMapping("/api/frames")
    WebJson.Frames frames(@RequestParam String time, @RequestParam(defaultValue = "30") int step,
                          @RequestParam(defaultValue = "40") int count, @RequestParam(required = false) String source) {
        return service.frames(time, step, count, source);
    }

    @GetMapping("/api/map")
    WebJson.Basemap basemap() {
        return service.basemap();
    }

    @GetMapping("/api/routes")
    WebJson.Routes routes() {
        return service.routes();
    }

    @GetMapping("/api/vehicle/{vehicle}")
    WebJson.VehicleDetail vehicle(@PathVariable String vehicle) {
        return service.vehicle(vehicle);
    }

    /** A stored trip's stops with the passages measured up to {@code time}, for the time selector. */
    @GetMapping("/api/trip")
    WebJson.VehicleDetail trip(@RequestParam("trip_id") String tripId, @RequestParam String time) {
        return service.trip(tripId, time);
    }

    @GetMapping("/api/agreement")
    AgreementStats agreement(@RequestParam(required = false) String since) {
        return service.agreement(since);
    }
}
