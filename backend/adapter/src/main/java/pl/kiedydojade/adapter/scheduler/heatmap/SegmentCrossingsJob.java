package pl.kiedydojade.adapter.scheduler.heatmap;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pl.kiedydojade.core.heatmap.port.SegmentCrossingStore;
import pl.kiedydojade.core.heatmap.service.HeatmapService;
import pl.kiedydojade.domain.time.Times;

/**
 * Keeps the heatmap's stored crossings up to date and its opening view ready. A failed run is logged and the job goes
 * on.
 */
@Component
@ConditionalOnProperty(name = "kiedy.polling-enabled", havingValue = "true", matchIfMissing = true)
class SegmentCrossingsJob {
    private static final Logger log = LoggerFactory.getLogger(SegmentCrossingsJob.class);

    private final SegmentCrossingStore crossings;
    private final HeatmapService heatmap;
    private final Clock clock;

    SegmentCrossingsJob(SegmentCrossingStore crossings, HeatmapService heatmap, Clock clock) {
        this.crossings = crossings;
        this.heatmap = heatmap;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "PT30S", fixedDelayString = "PT10M")
    void refresh() {
        try {
            int days = crossings.refresh(Times.local(clock.instant()).toLocalDate());
            log.debug("Built the segment crossings of {} days", days);
        } catch (Exception e) {
            log.error("Building the segment crossings failed", e);
        }
        try {
            heatmap.warmUp();
        } catch (Exception e) {
            log.error("Reading the heatmap ahead failed", e);
        }
    }
}
