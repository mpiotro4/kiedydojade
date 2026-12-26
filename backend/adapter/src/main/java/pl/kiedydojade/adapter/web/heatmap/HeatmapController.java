package pl.kiedydojade.adapter.web.heatmap;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.DigestUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.adapter.web.Pages;
import pl.kiedydojade.adapter.web.Params;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.heatmap.service.HeatmapJson;
import pl.kiedydojade.core.heatmap.service.HeatmapService;
import pl.kiedydojade.domain.heatmap.HeatFilter;
import pl.kiedydojade.domain.time.Times;
import tools.jackson.databind.json.JsonMapper;

/** The hot segments page and its JSON; the content comes from {@link HeatmapService}. */
@RestController
class HeatmapController {
    /** The longest period one request may pool. */
    static final int MAX_DAYS = 92;
    /** how long a browser may show the figures again without asking: they change slowly */
    static final String HEAT_CACHE = "public, max-age=600";
    private static final List<String> DAYS = List.of("weekday", "saturday", "sunday", "all");

    private final HeatmapService heatmap;
    private final List<String> lines;
    private final Clock clock;
    private final JsonMapper json;
    private Tagged tagged;

    HeatmapController(HeatmapService heatmap, KiedyProperties props, Clock clock, JsonMapper json) {
        this.json = json;
        this.heatmap = heatmap;
        this.lines = props.lines();
        this.clock = clock;
    }

    @GetMapping({"/heatmapa", "/dev/heatmapa"})
    ResponseEntity<Resource> page() {
        return Pages.html("heatmap.html");
    }

    /**
     * The geometry is large and changes only with the timetable: the browser keeps it and asks whether it is still
     * the same (ETag, answered 304 without the body).
     */
    @GetMapping("/api/segments")
    ResponseEntity<HeatmapJson.Segments> segments() {
        HeatmapJson.Segments segments = heatmap.segments();
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).eTag(tag(segments)).body(segments);
    }

    /** A weak tag of the content, worked out once per drawing. */
    private synchronized String tag(HeatmapJson.Segments segments) {
        if (tagged == null || tagged.of() != segments) {
            tagged = new Tagged(segments, "W/\"" + DigestUtils.md5DigestAsHex(json.writeValueAsBytes(segments)) + "\"");
        }
        return tagged.tag();
    }

    /**
     * {@code from}, {@code to}: service days, both inclusive (default: the 28 days up to today). {@code days}:
     * weekday, saturday, sunday or all (default weekday). {@code slot_from}, {@code slot_to}: half hours of the day,
     * 0 to 48, the end exclusive (default 14 to 18: 7:00 to 9:00). {@code line}: one collected line (default all).
     */
    @GetMapping("/api/segments/heat")
    ResponseEntity<HeatmapJson.Heat> heat(@RequestParam(required = false) String from, @RequestParam(required = false) String to,
                          @RequestParam(defaultValue = "weekday") String days,
                          @RequestParam(name = "slot_from", defaultValue = "" + HeatmapService.USUAL_SLOT_FROM) int slotFrom,
                          @RequestParam(name = "slot_to", defaultValue = "" + HeatmapService.USUAL_SLOT_TO) int slotTo,
                          @RequestParam(required = false) String line) {
        LocalDate today = Times.local(clock.instant()).toLocalDate();
        LocalDate last = Params.blank(to) ? today : Params.date(to);
        LocalDate first = Params.blank(from) ? last.minusDays(HeatmapService.USUAL_DAYS - 1) : Params.date(from);
        if (last.isBefore(first) || ChronoUnit.DAYS.between(first, last) >= MAX_DAYS) {
            throw bad("from must not be after to, and the period at most " + MAX_DAYS + " days");
        }
        if (!DAYS.contains(days)) {
            throw bad("days must be one of " + DAYS);
        }
        if (slotFrom < 0 || slotTo > 48 || slotFrom >= slotTo) {
            throw bad("slots must be 0 <= slot_from < slot_to <= 48");
        }
        if (!Params.blank(line) && !lines.contains(line)) {
            throw bad("line must be one of the collected lines " + lines);
        }
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, HEAT_CACHE)
                .body(heatmap.heat(new HeatFilter(first, last.plusDays(1), days.equals("all") ? null : days, slotFrom,
                        slotTo, Params.blank(line) ? null : line)));
    }

    private static ResponseStatusException bad(String why) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, why);
    }

    private record Tagged(HeatmapJson.Segments of, String tag) {}
}
