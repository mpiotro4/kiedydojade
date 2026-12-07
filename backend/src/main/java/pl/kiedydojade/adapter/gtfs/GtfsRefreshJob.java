package pl.kiedydojade.adapter.gtfs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pl.kiedydojade.domain.tracking.LiveTracking;
import pl.kiedydojade.domain.tracking.TimetableAhead;

/**
 * Fetches the GTFS feed again every night, has the running app pick it up and saves the coming days. A failure is logged and the
 * previous feed stays in use; the next night tries again.
 */
@Component
@ConditionalOnProperty(name = "kiedy.polling-enabled", havingValue = "true", matchIfMissing = true)
class GtfsRefreshJob {
    private static final Logger log = LoggerFactory.getLogger(GtfsRefreshJob.class);

    private final GtfsDownloader downloader;
    private final LiveTracking tracking;
    private final TimetableAhead ahead;

    GtfsRefreshJob(GtfsDownloader downloader, LiveTracking tracking, TimetableAhead ahead) {
        this.downloader = downloader;
        this.tracking = tracking;
        this.ahead = ahead;
    }

    /** Right after start, so the coming days are in the database without waiting for the night. */
    @Scheduled(initialDelay = 60_000, fixedDelay = Long.MAX_VALUE)
    void saveAheadAtStart() {
        saveAhead();
    }

    private void saveAhead() {
        try {
            var outcome = ahead.saveAhead();
            outcome.failed().forEach((day, e) -> log.error("Could not save the timetable of {}", day, e));
            log.info("Timetable saved for {} coming days, {} failed", outcome.saved().size(), outcome.failed().size());
        } catch (Exception e) {
            log.error("Saving the coming days' timetable failed", e);
        }
    }

    @Scheduled(cron = "${kiedy.gtfs-refresh-cron}", zone = "Europe/Warsaw")
    void refresh() {
        try {
            downloader.refresh();
            tracking.reloadTimetable();
            saveAhead();
        } catch (Exception e) {
            log.error("GTFS refresh failed, keeping the previous feed", e);
        }
    }
}
