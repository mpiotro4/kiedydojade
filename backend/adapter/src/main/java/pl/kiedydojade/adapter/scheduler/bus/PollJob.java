package pl.kiedydojade.adapter.scheduler.bus;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pl.kiedydojade.core.bus.tracking.LiveTracking;

/** Polls the city API on a fixed rate. A failed poll is logged and shown on the page; the job never stops. */
@Component
@ConditionalOnProperty(name = "kiedy.polling-enabled", havingValue = "true", matchIfMissing = true)
class PollJob {
    private static final Logger log = LoggerFactory.getLogger(PollJob.class);

    /** A summary line this often while all is well (a poll every 15 s: 20 = every 5 minutes). */
    private static final int HEARTBEAT_EVERY = 20;

    private final LiveTracking tracking;
    private int polls;
    private int failures;          // in a row
    private boolean outsideHours;

    PollJob(LiveTracking tracking) {
        this.tracking = tracking;
    }

    @Scheduled(fixedRateString = "${kiedy.poll-interval}")
    void poll() {
        long started = System.nanoTime();
        try {
            int stored = tracking.pollOnce();
            long ms = (System.nanoTime() - started) / 1_000_000;
            if (stored < 0) {
                if (!outsideHours) {
                    log.info("Outside the collection hours: not polling until they start");
                }
                outsideHours = true;
                return;
            }
            if (outsideHours) {
                log.info("Collection hours started: polling");
                outsideHours = false;
            }
            polls++;
            if (failures > 0) {
                log.info("Polling works again after {} failed poll(s): {} readings in {} ms", failures, stored, ms);
                failures = 0;
            } else if (polls == 1 || polls % HEARTBEAT_EVERY == 0) {
                log.info("Poll #{}: {} readings stored in {} ms", polls, stored, ms);
            } else {
                log.debug("Poll #{}: {} readings stored in {} ms", polls, stored, ms);
            }
        } catch (Exception e) {
            failures++;
            tracking.recordError(e.getMessage() != null ? e.getMessage() : e.toString());
            log.error("Poll failed ({} in a row)", failures, e);
        }
    }
}
