package pl.kiedydojade.adapter.web;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.domain.model.Times;
import pl.kiedydojade.domain.port.ParkingStore;

/** The parking page: free spaces now, today's course, and the typical course on a chosen weekday. */
@RestController
class ParkingController {
    private static final int BUCKET_MIN = 15;

    private final ParkingStore store;
    private final Clock clock;

    ParkingController(ParkingStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @GetMapping("/parkingi")
    ResponseEntity<Resource> page() {
        return ResponseEntity.ok().contentType(new MediaType("text", "html", java.nio.charset.StandardCharsets.UTF_8))
                .body(new ClassPathResource("static/parking.html"));
    }

    public record Lot(String id, String name, Integer capacity, Double lat, Double lon, int free, String at,
                      boolean stale) {}

    public record Point(int minute, int free) {}

    public record ProfilePoint(int minute, double avg, double p10, double p90, int samples) {}

    public record Chart(String lotId, String name, Integer capacity, int weekday, String weekdayName, String date,
                        int days, int bucketMin, List<ProfilePoint> profile, List<Point> day) {}

    @GetMapping("/api/parking")
    List<Lot> lots() {
        Instant now = clock.instant();
        return store.latest().stream().map(l -> new Lot(l.spot().id(), l.spot().name(), l.spot().capacity(),
                l.spot().lat(), l.spot().lon(), l.spot().free(), Times.hms(l.at()),
                now.getEpochSecond() - l.at().getEpochSecond() > 15 * 60)).toList();
    }

    /** {@code weekday}: 1 = Monday..7 (default today). {@code date}: the day whose real course is overlaid (default today if it is that weekday). */
    @GetMapping("/api/parking/chart")
    Chart chart(@RequestParam String lot, @RequestParam(required = false) Integer weekday,
                @RequestParam(required = false) String date) {
        var info = store.latest().stream().filter(l -> l.spot().id().equals(lot)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown car park: " + lot));
        LocalDate today = Times.local(clock.instant()).toLocalDate();
        LocalDate day;
        try {
            day = date == null || date.isBlank() ? today : LocalDate.parse(date);
        } catch (java.time.format.DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad date: " + date);
        }
        int dow = weekday != null ? weekday : day.getDayOfWeek().getValue();
        if (dow < 1 || dow > 7) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "weekday must be 1..7");
        }
        var profile = store.profile(lot, dow, BUCKET_MIN).stream()
                .map(p -> new ProfilePoint(p.minuteOfDay(), round1(p.avgFree()), round1(p.p10()), round1(p.p90()),
                        p.samples())).toList();
        List<Point> real = List.of();
        if (day.getDayOfWeek().getValue() == dow) {
            var from = day.atStartOfDay(Times.LOCAL).toInstant();
            real = store.samples(lot, from, day.plusDays(1).atStartOfDay(Times.LOCAL).toInstant()).stream()
                    .map(s -> {
                        var t = Times.local(s.at());
                        return new Point(t.getHour() * 60 + t.getMinute(), s.free());
                    }).toList();
        }
        return new Chart(lot, info.spot().name(), info.spot().capacity(), dow,
                java.time.DayOfWeek.of(dow).getDisplayName(TextStyle.FULL, Locale.forLanguageTag("pl")), day.toString(),
                store.daysOf(lot, dow), BUCKET_MIN, profile, real);
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
