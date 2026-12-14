package pl.kiedydojade.adapter.web;

import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The parking page and its JSON endpoints. */
@RestController
class ParkingController {
    private final ParkingService service;

    ParkingController(ParkingService service) {
        this.service = service;
    }

    @GetMapping("/parkingi")
    ResponseEntity<Resource> page() {
        return ResponseEntity.ok().contentType(new MediaType("text", "html", java.nio.charset.StandardCharsets.UTF_8))
                .body(new ClassPathResource("static/parking.html"));
    }

    @GetMapping("/api/parking")
    List<ParkingJson.Lot> lots() {
        return service.lots();
    }

    /** {@code weekday}: 1 = Monday..7 (default today). {@code date}: the day whose real course is overlaid (default today if it is that weekday). */
    @GetMapping("/api/parking/chart")
    ParkingJson.Chart chart(@RequestParam String lot, @RequestParam(required = false) Integer weekday,
                            @RequestParam(required = false) String date) {
        return service.chart(lot, weekday, date);
    }
}
