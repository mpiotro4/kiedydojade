package pl.kiedydojade.adapter.web;

import java.time.Instant;
import java.time.LocalDate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.core.service.ScheduleJson;
import pl.kiedydojade.core.service.ScheduleService;

/** The timetable page ("Rozkład jazdy") and its JSON; the content comes from {@link ScheduleService}. */
@RestController
class ScheduleController {
    private final ScheduleService schedules;

    ScheduleController(ScheduleService schedules) {
        this.schedules = schedules;
    }

    @GetMapping("/rozklad")
    ResponseEntity<Resource> page() {
        return ResponseEntity.ok().contentType(new MediaType("text", "html", java.nio.charset.StandardCharsets.UTF_8)).body(new ClassPathResource("static/schedule.html"));
    }

    @GetMapping("/api/schedule/options")
    ScheduleJson.Options options(@RequestParam(required = false) String line,
                                 @RequestParam(required = false) String date) {
        String l = collectedLine(line);
        LocalDate day = Params.blank(date) ? null : Params.date(date);
        return schedules.options(l, day);
    }

    /** {@code at}: the chosen moment (ISO; local time without an offset), default now. Its date picks the day. */
    @GetMapping("/api/schedule")
    ScheduleJson.Schedule schedule(@RequestParam(required = false) String line, @RequestParam String direction,
                                   @RequestParam String stop, @RequestParam(required = false) String at) {
        String l = collectedLine(line);
        Instant moment = Params.blank(at) ? null : Params.time(at);
        return schedules.schedule(l, direction, stop, moment);
    }

    private String collectedLine(String line) {
        String l = schedules.lineOrDefault(line);
        if (!schedules.collects(l)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "line not collected: " + l);
        }
        return l;
    }
}
