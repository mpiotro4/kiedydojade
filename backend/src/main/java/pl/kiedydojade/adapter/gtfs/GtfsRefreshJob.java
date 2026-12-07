package pl.kiedydojade.adapter.gtfs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pl.kiedydojade.domain.tracking.LiveTracking;

/**
 * Fetches the GTFS feed again every night and has the running app pick it up. A failure is logged and the
 * previous feed stays in use; the next night tries again.
 */
@Component
@ConditionalOnProperty(name = "kiedy.polling-enabled", havingValue = "true", matchIfMissing = true)
class GtfsRefreshJob {
    private static final Logger log = LoggerFactory.getLogger(GtfsRefreshJob.class);

    private final GtfsDownloader downloader;
    private final LiveTracking tracking;

    GtfsRefreshJob(GtfsDownloader downloader, LiveTracking tracking) {
        this.downloader = downloader;
        this.tracking = tracking;
    }

    @Scheduled(cron = "${kiedy.gtfs-refresh-cron}", zone = "Europe/Warsaw")
    void refresh() {
        try {
            downloader.refresh();
            tracking.reloadTimetable();
        } catch (Exception e) {
            log.error("GTFS refresh failed, keeping the previous feed", e);
        }
    }
}
