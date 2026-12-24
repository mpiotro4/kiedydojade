package pl.kiedydojade.adapter.scheduler.forecast;

import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pl.kiedydojade.core.forecast.port.Forecaster;

/**
 * Loads a day's typical times before anyone asks for a forecast: right after the start, and shortly before midnight
 * for the next day. Otherwise the first click on a bus would wait for them. Once loaded, a run costs nothing.
 */
@Component
@ConditionalOnProperty(name = "kiedy.polling-enabled", havingValue = "true", matchIfMissing = true)
class ForecastWarmupJob {
    private static final Logger log = LoggerFactory.getLogger(ForecastWarmupJob.class);
    private static final Duration AHEAD = Duration.ofMinutes(15);

    private final Forecaster forecaster;
    private final Clock clock;

    ForecastWarmupJob(Forecaster forecaster, Clock clock) {
        this.forecaster = forecaster;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "PT5S", fixedDelayString = "PT1M")
    void warmUp() {
        try {
            var now = clock.instant();
            forecaster.prepare(now);
            forecaster.prepare(now.plus(AHEAD));
        } catch (Exception e) {
            log.error("Loading the typical times failed", e);
        }
    }
}
