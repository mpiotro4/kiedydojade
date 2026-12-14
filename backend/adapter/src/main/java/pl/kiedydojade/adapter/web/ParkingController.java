package pl.kiedydojade.adapter.web;

import java.time.LocalDate;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.core.service.ParkingJson;
import pl.kiedydojade.core.service.ParkingService;

/** The parking page and its JSON; the content comes from {@link ParkingService}. */
@RestController
class ParkingController {
    private final ParkingService parking;

    ParkingController(ParkingService parking) {
        this.parking = parking;
    }

    @GetMapping("/parkingi")
    ResponseEntity<Resource> page() {
        return ResponseEntity.ok().contentType(new MediaType("text", "html", java.nio.charset.StandardCharsets.UTF_8))
                .body(new ClassPathResource("static/parking.html"));
    }

    @GetMapping("/api/parking")
    List<ParkingJson.Lot> lots() {
        return parking.lots();
    }

    /** {@code weekday}: 1 = Monday..7 (default today). {@code date}: the day whose real course is overlaid (default today if it is that weekday). */
    @GetMapping("/api/parking/chart")
    ParkingJson.Chart chart(@RequestParam String lot, @RequestParam(required = false) Integer weekday,
                            @RequestParam(required = false) String date) {
        LocalDate day = Params.blank(date) ? null : Params.date(date);
        if (weekday != null && (weekday < 1 || weekday > 7)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "weekday must be 1..7");
        }
        return parking.chart(lot, weekday, day)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown car park: " + lot));
    }
}
