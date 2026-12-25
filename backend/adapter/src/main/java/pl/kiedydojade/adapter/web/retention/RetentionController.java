package pl.kiedydojade.adapter.web.retention;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * How far back the database goes, for the pages to say (public, deploy/Caddyfile). The deletion itself is
 * deploy/archive.sh, which reads the same ARCHIVE_* settings; without ARCHIVE_REMOTE it does nothing, and the
 * answer is all nulls.
 */
@RestController
class RetentionController {
    /** Days kept: stop passages and timetables, raw positions, recorded forecasts. */
    record Retention(Integer days, Integer positionsDays, Integer forecastsDays) {}

    private final Retention retention;

    RetentionController(@Value("${ARCHIVE_REMOTE:}") String remote,
                        @Value("${ARCHIVE_KEEP_DAYS:30}") int days,
                        @Value("${ARCHIVE_KEEP_DAYS_POSITIONS:3}") int positionsDays,
                        @Value("${ARCHIVE_KEEP_DAYS_FORECASTS:3}") int forecastsDays) {
        retention = remote.isBlank() ? new Retention(null, null, null)
                : new Retention(days, positionsDays, forecastsDays);
    }

    @GetMapping("/api/retention")
    Retention retention() {
        return retention;
    }
}
