package pl.kiedydojade.adapter.web.planner;

import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.adapter.web.Pages;
import pl.kiedydojade.adapter.web.Params;
import pl.kiedydojade.core.planner.service.PlanJson;
import pl.kiedydojade.core.planner.service.PlannerService;

/** The trip planner for riders, the app's main page, and its JSON; the content comes from {@link PlannerService}. */
@RestController
class PlannerController {
    private final PlannerService planner;

    PlannerController(PlannerService planner) {
        this.planner = planner;
    }

    @GetMapping("/app")
    ResponseEntity<Resource> page() {
        return Pages.html("planner.html");
    }

    /** The stops of the line on that day (default today), each with the stops reachable from it. */
    @GetMapping("/api/plan/stops")
    PlanJson.Stops stops(@RequestParam(required = false) String date) {
        return planner.stops(Params.blank(date) ? null : Params.date(date));
    }

    /**
     * The next buses from {@code from} to {@code to} (stop names without the pole code) after {@code at}
     * (ISO; local time without an offset; default now).
     */
    @GetMapping("/api/plan")
    PlanJson.Plan plan(@RequestParam String from, @RequestParam String to, @RequestParam(required = false) String at) {
        if (from.isBlank() || to.isBlank() || from.equals(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pick two different stops");
        }
        return planner.plan(from, to, Params.blank(at) ? null : Params.time(at));
    }

    /**
     * What the given buses ({@code trip_id}, repeatable) did at {@code to} on the days before: median and spread of the
     * delay of the same run (same departure time and headsign), for the planner's chart.
     */
    @GetMapping("/api/plan/typical")
    PlanJson.TypicalDelays typical(@RequestParam String from, @RequestParam String to,
                                   @RequestParam(name = "trip_id") List<String> tripIds,
                                   @RequestParam(required = false) String at) {
        if (from.isBlank() || to.isBlank() || from.equals(to) || tripIds.size() > 12) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pick two different stops and a few buses");
        }
        return planner.typical(from, to, tripIds, Params.blank(at) ? null : Params.time(at));
    }
}
