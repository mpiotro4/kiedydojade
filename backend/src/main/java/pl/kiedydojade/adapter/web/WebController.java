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
import pl.kiedydojade.domain.port.ObservationStore;
import pl.kiedydojade.domain.tracking.LiveTracking;

/** The two pages and their JSON endpoints. Knows nothing about how data is collected. */
@RestController
class WebController {
    private final LiveTracking tracking;
    private final ObservationStore store;
    private final KiedyProperties props;
    private final Clock clock;

    WebController(LiveTracking tracking, ObservationStore store, KiedyProperties props, Clock clock) {
        this.tracking = tracking;
        this.store = store;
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
        return Presenter.live(tracking.state(), props.lines(), clock.instant(), props.filters().maxAgeS() * 2);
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

    @GetMapping("/api/agreement")
    AgreementStats agreement(@RequestParam(required = false) String since) {
        Instant from = since == null || since.isBlank() ? null : OffsetDateTime.parse(since).toInstant();
        return store.agreement(from);
    }
}
