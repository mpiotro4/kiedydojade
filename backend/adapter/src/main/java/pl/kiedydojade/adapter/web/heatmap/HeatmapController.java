package pl.kiedydojade.adapter.web.heatmap;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.util.DigestUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.kiedydojade.adapter.web.Pages;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.heatmap.service.HeatmapJson;
import pl.kiedydojade.core.heatmap.service.HeatmapService;
import pl.kiedydojade.domain.heatmap.HeatFilter;
import pl.kiedydojade.domain.time.Times;
import tools.jackson.databind.json.JsonMapper;

/** The hot segments page and its JSON; the content comes from {@link HeatmapService}. */
@RestController
class HeatmapController {
    /** how long a browser may show the figures again without asking: they change slowly */
    static final String HEAT_CACHE = "public, max-age=600";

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

    /** The parameters are those of {@link HeatParams}. */
    @GetMapping("/api/segments/heat")
    ResponseEntity<HeatmapJson.Heat> heat(@RequestParam Map<String, String> params) {
        HeatFilter filter = HeatParams.filter(params::get, Times.local(clock.instant()).toLocalDate());
        if (filter.line() != null && !lines.contains(filter.line())) {
            throw HeatParams.bad("line must be one of the collected lines " + lines);
        }
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, HEAT_CACHE).body(heatmap.heat(filter));
    }

    private record Tagged(HeatmapJson.Segments of, String tag) {}
}
