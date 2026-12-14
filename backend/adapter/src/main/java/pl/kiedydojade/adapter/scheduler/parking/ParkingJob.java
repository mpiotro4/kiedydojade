package pl.kiedydojade.adapter.scheduler.parking;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pl.kiedydojade.core.parking.port.ParkingSource;
import pl.kiedydojade.core.parking.port.ParkingStore;

/** Saves the free parking spaces on a fixed rate. A failure is logged; the job never stops. */
@Component
@ConditionalOnProperty(name = "kiedy.parking.enabled", havingValue = "true", matchIfMissing = true)
class ParkingJob {
    private static final Logger log = LoggerFactory.getLogger(ParkingJob.class);

    private final ParkingSource source;
    private final ParkingStore store;
    private final Clock clock;
    private int polls;

    ParkingJob(ParkingSource source, ParkingStore store, Clock clock) {
        this.source = source;
        this.store = store;
        this.clock = clock;
    }

    @Scheduled(fixedRateString = "${kiedy.parking.poll-interval}")
    void poll() {
        try {
            var spots = source.fetch();
            store.save(clock.instant(), spots);
            if (polls++ % 30 == 0) {
                log.info("Parking: {} car parks saved (poll #{})", spots.size(), polls);
            }
        } catch (Exception e) {
            log.error("Parking poll failed: {}", e.toString());
        }
    }
}
