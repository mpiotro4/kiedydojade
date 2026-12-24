package pl.kiedydojade.adapter.web.timetable;

import java.time.Instant;
import java.time.LocalDate;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.adapter.web.Pages;
import pl.kiedydojade.adapter.web.Params;
import pl.kiedydojade.core.timetable.service.ScheduleJson;
import pl.kiedydojade.core.timetable.service.ScheduleService;
import pl.kiedydojade.domain.enums.Language;

/** The timetable page ("Rozkład jazdy") and its JSON; the content comes from {@link ScheduleService}. */
@RestController
class ScheduleController {
    private final ScheduleService schedules;

    ScheduleController(ScheduleService schedules) {
        this.schedules = schedules;
    }

    @GetMapping({"/rozklad", "/dev/rozklad"})
    ResponseEntity<Resource> page() {
        return Pages.html("schedule.html");
    }

    @GetMapping("/api/schedule/options")
    ScheduleJson.Options options(@RequestParam(required = false) String line,
                                 @RequestParam(required = false) String date) {
        String l = collectedLine(line);
        LocalDate day = Params.blank(date) ? null : Params.date(date);
        return schedules.options(l, day);
    }

    /**
     * {@code at}: the chosen moment (ISO; local time without an offset), default now. Its date picks the day.
     * Public, so forecasts only for today and yesterday.
     */
    @GetMapping("/api/schedule")
    ScheduleJson.Schedule schedule(@RequestParam(required = false) String line, @RequestParam String direction,
                                   @RequestParam String stop, @RequestParam(required = false) String at,
                                   @RequestHeader(name = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return board(line, direction, stop, at, false, acceptLanguage);
    }

    /** The same with forecasts for any day; private (behind the password). */
    @GetMapping("/api/dev/schedule")
    ScheduleJson.Schedule devSchedule(@RequestParam(required = false) String line, @RequestParam String direction,
                                      @RequestParam String stop, @RequestParam(required = false) String at,
                                      @RequestHeader(name = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return board(line, direction, stop, at, true, acceptLanguage);
    }

    private ScheduleJson.Schedule board(String line, String direction, String stop, String at, boolean anyDay,
                                        String acceptLanguage) {
        String l = collectedLine(line);
        Instant moment = Params.blank(at) ? null : Params.time(at);
        return schedules.schedule(l, direction, stop, moment, anyDay, Language.fromHeader(acceptLanguage));
    }

    private String collectedLine(String line) {
        String l = schedules.lineOrDefault(line);
        if (!schedules.collects(l)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "line not collected: " + l);
        }
        return l;
    }
}
