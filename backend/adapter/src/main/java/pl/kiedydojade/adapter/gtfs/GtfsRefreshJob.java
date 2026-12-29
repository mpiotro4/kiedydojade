package pl.kiedydojade.adapter.gtfs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.core.timetable.TimetableAhead;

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
    private final boolean saveAtStart;
    private boolean frequenciesFetched;

    GtfsRefreshJob(GtfsDownloader downloader, LiveTracking tracking, TimetableAhead ahead, KiedyProperties props) {
        this.downloader = downloader;
        this.tracking = tracking;
        this.ahead = ahead;
        this.saveAtStart = props.timetableSaveAtStart();
    }

    /** Right after start, so the coming days are in the database without waiting for the night (can be turned off). */
    @Scheduled(initialDelay = 60_000, fixedDelay = Long.MAX_VALUE)
    void saveAheadAtStart() {
        if (saveAtStart) {
            saveAhead();
        } else {
            log.info("Not saving the coming days' timetable at start (kiedy.timetable-save-at-start=false)");
        }
    }

    private void saveAhead() {
        log.info("Saving the timetable of the coming days");
        try {
            var outcome = ahead.saveAhead();
            outcome.failed().forEach((day, e) -> log.error("Could not save the timetable of {}", day, e));
            log.info("Timetable saved for {} coming days {}, {} failed", outcome.saved().size(), outcome.saved(),
                    outcome.failed().size());
        } catch (Exception e) {
            log.error("Saving the coming days' timetable failed", e);
        }
    }

    /**
     * Self-healing: if the timetable in use has no trips of today (the feed is stale or the night's refresh failed), every
     * half hour fetch the feed again until it has them. The same, but once, when an older version of the app has not
     * unpacked the metro's frequencies.
     */
    @Scheduled(initialDelay = 120_000, fixedDelay = 1_800_000)
    void healStaleTimetable() {
        if (!tracking.hasTimetableForToday()) {
            log.warn("The timetable in use has no trips of today: fetching the GTFS feed again");
            refresh();
        } else if (!frequenciesFetched && downloader.lacksFrequencies()) {
            log.warn("The unpacked GTFS feed has no metro frequencies: fetching it again");
            frequenciesFetched = refresh();                         // the feed itself may have none: no use asking again
        }
    }

    @Scheduled(cron = "${kiedy.gtfs-refresh-cron}", zone = "Europe/Warsaw")
    boolean refresh() {
        log.info("Nightly GTFS refresh started");
        try {
            downloader.refresh();
            tracking.reloadTimetable();
            log.info("Today's timetable reloaded from the new feed");
            saveAhead();
            log.info("Nightly GTFS refresh finished");
            return true;
        } catch (Exception e) {
            log.error("GTFS refresh failed, keeping the previous feed", e);
            return false;
        }
    }
}
