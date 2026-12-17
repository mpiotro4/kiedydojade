package pl.kiedydojade.core.heatmap.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.heatmap.SegmentShapes;
import pl.kiedydojade.core.heatmap.port.SegmentHeatStore;
import pl.kiedydojade.domain.enums.Precision;
import pl.kiedydojade.domain.heatmap.HeatFilter;
import pl.kiedydojade.domain.heatmap.SegmentHeat;
import pl.kiedydojade.domain.timetable.Timetable;

/**
 * The map of hot segments (PLAN.md, "Nowe funkcje" 3): where buses of all collected lines lose time. The segments
 * are drawn from the timetable in memory; their figures are pooled from the measured crossings in the chosen window
 * and kept for a few minutes, since the same filter is asked again whenever the page is opened.
 */
@Service
public class HeatmapService {
    static final Duration CACHE_FOR = Duration.ofMinutes(10);
    private static final int CACHED_FILTERS = 32;

    private final LiveTracking tracking;
    private final SegmentHeatStore store;
    private final Clock clock;
    private final int minCrossings;
    private final List<String> lines;
    private final Map<HeatFilter, Cached> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<HeatFilter, Cached> eldest) {
            return size() > CACHED_FILTERS;
        }
    };
    private Timetable drawnFrom;
    private HeatmapJson.Segments drawn;

    public HeatmapService(LiveTracking tracking, SegmentHeatStore store, Clock clock, KiedyProperties props) {
        this.tracking = tracking;
        this.store = store;
        this.clock = clock;
        this.minCrossings = props.forecastSettings().minCrossings();
        this.lines = props.lines();
        this.drawn = new HeatmapJson.Segments(lines, List.of());
    }

    /** Every segment of the timetable in memory (empty while it loads); drawn again only when it changes. */
    public synchronized HeatmapJson.Segments segments() {
        Timetable tt = tracking.state().timetable();
        if (tt != null && tt != drawnFrom) {
            drawn = new HeatmapJson.Segments(lines, SegmentShapes.of(tt).stream()
                    .map(s -> new HeatmapJson.Segment(s.fromStop(), s.toStop(), s.fromName(), s.toName(), s.lines(),
                            s.points())).toList());
            drawnFrom = tt;
        }
        return drawn;
    }

    public HeatmapJson.Heat heat(HeatFilter f) {
        Instant now = clock.instant();
        List<SegmentHeat> rows;
        synchronized (cache) {
            Cached c = cache.get(f);
            rows = c != null && now.isBefore(c.until()) ? c.rows() : null;
        }
        if (rows == null) {
            rows = store.heat(f);
            synchronized (cache) {
                cache.put(f, new Cached(rows, now.plus(CACHE_FOR)));
            }
        }
        var cells = rows.stream().map(r -> new HeatmapJson.Cell(r.fromStop(), r.toStop(), r.count(), round(r.medianS()),
                round(r.p10S()), round(r.p90S()), r.scheduledS() == null ? null : round(r.scheduledS()),
                round(r.typicalS()), r.typicalCount())).toList();
        return new HeatmapJson.Heat(f.from().toString(), f.to().minusDays(1).toString(),
                f.dayGroup() == null ? "all" : f.dayGroup(), f.slotFrom(), f.slotTo(), f.line(), minCrossings, cells);
    }

    private static double round(double v) {
        return Precision.TENTH.round(v);
    }

    private record Cached(List<SegmentHeat> rows, Instant until) {}
}
