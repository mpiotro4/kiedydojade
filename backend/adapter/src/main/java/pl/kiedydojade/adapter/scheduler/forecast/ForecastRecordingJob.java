package pl.kiedydojade.adapter.scheduler.forecast;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pl.kiedydojade.core.forecast.service.ForecastRecordingService;

/** Keeps the forecasts of the buses on their way (see {@link ForecastRecordingService}). A failed run is logged and the job goes on. */
@Component
@ConditionalOnProperty(name = {"kiedy.polling-enabled", "kiedy.forecast.recording.enabled"}, havingValue = "true", matchIfMissing = true)
class ForecastRecordingJob {
    private static final Logger log = LoggerFactory.getLogger(ForecastRecordingJob.class);

    private final ForecastRecordingService recording;

    ForecastRecordingJob(ForecastRecordingService recording) {
        this.recording = recording;
    }

    @Scheduled(initialDelayString = "${kiedy.forecast.recording.interval:5m}",
            fixedRateString = "${kiedy.forecast.recording.interval:5m}")
    void record() {
        try {
            int n = recording.record();
            if (n > 0) {
                log.debug("Stored {} forecasts", n);
            }
        } catch (Exception e) {
            log.error("Storing the forecasts failed", e);
        }
    }
}
