package pl.kiedydojade.adapter.scheduler.planner;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pl.kiedydojade.core.planner.service.PlannerService;

/**
 * Gives the trip planner its timetable soon after the start and whenever the live map takes up a new one (at midnight and
 * after the nightly feed). A run with nothing to do costs nothing.
 */
@Component
@ConditionalOnProperty(name = "kiedy.polling-enabled", havingValue = "true", matchIfMissing = true)
class PlannerTimetableJob {
    private static final Logger log = LoggerFactory.getLogger(PlannerTimetableJob.class);

    private final PlannerService planner;

    PlannerTimetableJob(PlannerService planner) {
        this.planner = planner;
    }

    @Scheduled(initialDelayString = "PT5S", fixedDelayString = "PT20S")
    void refresh() {
        long t0 = System.nanoTime();
        try {
            if (planner.refreshTimetable()) {
                log.info("The trip planner's timetable was loaded in {} ms", (System.nanoTime() - t0) / 1_000_000);
            }
        } catch (Exception e) {
            log.error("Loading the trip planner's timetable failed, the previous one (if any) stays in use", e);
        }
    }
}
