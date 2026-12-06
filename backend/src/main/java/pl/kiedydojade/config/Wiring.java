package pl.kiedydojade.config;

import java.time.Clock;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import pl.kiedydojade.adapter.cityapi.LivePositionSource;
import pl.kiedydojade.adapter.db.JdbcObservationStore;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.domain.port.ObservationStore;
import pl.kiedydojade.domain.port.PositionSource;
import pl.kiedydojade.domain.port.TimetableSource;
import pl.kiedydojade.domain.tracking.LiveTracking;

/** Builds the framework-free domain objects and their adapters. */
@Configuration
class Wiring {
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    TimetableSource timetableSource(KiedyProperties p) {
        return new GtfsTimetableSource(gtfsDir(p.gtfsDir()), p.lines());
    }

    /** A relative path is looked up from the working directory, then from its parent (repo root vs. backend/). */
    static java.nio.file.Path gtfsDir(String configured) {
        var path = java.nio.file.Path.of(configured);
        for (var candidate : new java.nio.file.Path[] {path, java.nio.file.Path.of("..").resolve(path)}) {
            if (java.nio.file.Files.isRegularFile(candidate.resolve("calendar_dates.txt"))
                    || java.nio.file.Files.isRegularFile(candidate.resolve("calendar.txt"))) {
                return candidate.toAbsolutePath().normalize();
            }
        }
        throw new IllegalStateException("GTFS directory not found: " + path.toAbsolutePath().normalize()
                + " (set KIEDY_GTFS_DIR; download from https://mkuran.pl/gtfs/warsaw.zip)");
    }

    @Bean
    PositionSource positionSource(KiedyProperties p, Clock clock) {
        if (p.ztmApiKey() == null || p.ztmApiKey().isBlank()) {
            throw new IllegalStateException("ZTM_API_KEY is not set (environment variable or .env)");
        }
        return new LivePositionSource(p.ztmApiUrl(), p.ztmApiKey(), p.gtfsRtUrl(), Set.copyOf(p.lines()), clock);
    }

    @Bean
    ObservationStore observationStore(JdbcTemplate jdbc) {
        return new JdbcObservationStore(jdbc);
    }

    @Bean
    LiveTracking liveTracking(KiedyProperties p, TimetableSource timetables, PositionSource positions,
                              ObservationStore store, Clock clock) {
        return new LiveTracking(timetables, positions, store, clock, p.windows(), p.filterSettings(),
                p.trackerSettings());
    }
}
