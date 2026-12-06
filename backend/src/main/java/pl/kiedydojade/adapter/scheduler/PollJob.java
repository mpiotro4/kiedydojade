package pl.kiedydojade.adapter.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pl.kiedydojade.domain.tracking.LiveTracking;

/** Polls the city API on a fixed rate. A failed poll is logged and shown on the page; the job never stops. */
@Component
@ConditionalOnProperty(name = "kiedy.polling-enabled", havingValue = "true", matchIfMissing = true)
class PollJob {
    private static final Logger log = LoggerFactory.getLogger(PollJob.class);

    private final LiveTracking tracking;

    PollJob(LiveTracking tracking) {
        this.tracking = tracking;
    }

    @Scheduled(fixedRateString = "${kiedy.poll-interval}")
    void poll() {
        try {
            tracking.pollOnce();
        } catch (Exception e) {
            tracking.recordError(e.getMessage() != null ? e.getMessage() : e.toString());
            log.error("Poll failed", e);
        }
    }
}
