package pl.kiedydojade.adapter.web;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The timetable page ("Rozkład jazdy") and its JSON endpoints. */
@RestController
class ScheduleController {
    private final ScheduleService service;

    ScheduleController(ScheduleService service) {
        this.service = service;
    }

    @GetMapping("/rozklad")
    ResponseEntity<Resource> page() {
        return ResponseEntity.ok().contentType(new MediaType("text", "html", java.nio.charset.StandardCharsets.UTF_8))
                .body(new ClassPathResource("static/schedule.html"));
    }

    @GetMapping("/api/schedule/options")
    ScheduleJson.Options options(@RequestParam(required = false) String line,
                                 @RequestParam(required = false) String date) {
        return service.options(line, date);
    }

    /** {@code at}: the chosen moment (ISO; local time without an offset), default now. Its date picks the day. */
    @GetMapping("/api/schedule")
    ScheduleJson.Schedule schedule(@RequestParam(required = false) String line, @RequestParam String direction,
                                   @RequestParam String stop, @RequestParam(required = false) String at) {
        return service.schedule(line, direction, stop, at);
    }
}
