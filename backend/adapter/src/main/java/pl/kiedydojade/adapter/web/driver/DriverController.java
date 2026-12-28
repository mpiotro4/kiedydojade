package pl.kiedydojade.adapter.web.driver;

import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.adapter.web.Params;
import pl.kiedydojade.core.driver.service.DriverJson;
import pl.kiedydojade.core.driver.service.DriverService;

/** What the driver app ({@code android/}) downloads. {@code date}: the service day, default today. */
@RestController
class DriverController {
    private final DriverService drivers;

    DriverController(DriverService drivers) {
        this.drivers = drivers;
    }

    @GetMapping("/api/driver/brigades")
    DriverJson.Brigades brigades(@RequestParam(required = false) String line, @RequestParam(required = false) String date) {
        return drivers.brigades(line, day(date));
    }

    @GetMapping("/api/driver/day")
    DriverJson.Day day(@RequestParam String line, @RequestParam String brigade,
                       @RequestParam(required = false) String date) {
        return drivers.day(line, brigade, day(date)).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "no brigade " + brigade + " of line " + line + " on that day"));
    }

    private static LocalDate day(String date) {
        return Params.blank(date) ? null : Params.date(date);
    }
}
