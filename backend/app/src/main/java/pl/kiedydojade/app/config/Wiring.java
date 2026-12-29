package pl.kiedydojade.app.config;

import java.time.Clock;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import pl.kiedydojade.adapter.cityapi.parking.LiveParkingSource;
import pl.kiedydojade.adapter.cityapi.bus.LivePositionSource;
import pl.kiedydojade.adapter.db.parking.JdbcParkingStore;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.parking.port.ParkingSource;
import pl.kiedydojade.core.parking.port.ParkingStore;
import pl.kiedydojade.adapter.db.bus.JdbcFleetHistory;
import pl.kiedydojade.adapter.db.bus.JdbcObservationStore;
import pl.kiedydojade.adapter.db.diagnostics.JdbcStoreStats;
import pl.kiedydojade.adapter.logging.MemoryLogBook;
import pl.kiedydojade.adapter.db.planner.JdbcRideHistory;
import pl.kiedydojade.adapter.db.timetable.JdbcTimetableView;
import pl.kiedydojade.adapter.db.timetable.JdbcTimetableArchive;
import pl.kiedydojade.adapter.gtfs.GtfsDownloader;
import pl.kiedydojade.adapter.gtfs.GtfsFeedInfo;
import pl.kiedydojade.adapter.gtfs.GtfsNetworkSource;
import pl.kiedydojade.core.sources.port.TimetableFeed;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.core.forecast.forecaster.SegmentForecaster;
import pl.kiedydojade.adapter.db.forecast.JdbcForecastStore;
import pl.kiedydojade.adapter.db.forecast.JdbcSegmentHistory;
import pl.kiedydojade.adapter.db.heatmap.JdbcSegmentCrossings;
import pl.kiedydojade.adapter.db.heatmap.JdbcSegmentHeat;
import pl.kiedydojade.core.heatmap.port.SegmentCrossingStore;
import pl.kiedydojade.core.heatmap.port.SegmentHeatStore;
import pl.kiedydojade.core.bus.port.FleetHistory;
import pl.kiedydojade.core.forecast.port.ForecastStore;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.core.diagnostics.port.LogBook;
import pl.kiedydojade.core.diagnostics.port.StoreStats;
import pl.kiedydojade.core.bus.port.ObservationStore;
import pl.kiedydojade.core.bus.port.PositionSource;
import pl.kiedydojade.core.planner.port.NetworkSource;
import pl.kiedydojade.core.planner.port.RideHistory;
import pl.kiedydojade.core.timetable.port.TimetableArchive;
import pl.kiedydojade.core.timetable.port.TimetableSource;
import pl.kiedydojade.core.timetable.port.TimetableView;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.core.timetable.TimetableAhead;
import pl.kiedydojade.domain.enums.GtfsFile;

/** Builds the framework-free domain objects and their adapters. */
@Configuration
class Wiring {
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    GtfsDownloader gtfsDownloader(KiedyProperties p) {
        // the directory the app reads from if it exists, so the refresh replaces what is actually in use
        return new GtfsDownloader(p.gtfsUrl(), findGtfsDir(p.gtfsDir()).orElse(java.nio.file.Path.of(p.gtfsDir())));
    }

    @Bean
    TimetableFeed timetableFeed(GtfsDownloader downloader) {
        return new GtfsFeedInfo(downloader.target());
    }

    /** Uses the GTFS directory if it exists; otherwise downloads the feed first (first start in a fresh container). */
    @Bean
    TimetableSource timetableSource(KiedyProperties p, GtfsDownloader downloader) {
        var dir = findGtfsDir(p.gtfsDir());
        if (dir.isEmpty()) {
            try {
                downloader.refresh();
            } catch (java.io.IOException e) {
                throw new IllegalStateException("GTFS directory not found and the download failed ("
                        + p.gtfsUrl() + "); set KIEDY_GTFS_DIR to an unpacked feed", e);
            }
            dir = findGtfsDir(p.gtfsDir());
        }
        return new GtfsTimetableSource(dir.orElseThrow(() -> new IllegalStateException(
                "GTFS directory not found: " + p.gtfsDir())), p.lines());
    }

    /**
     * A relative path is looked up from the working directory, then from its parent and grandparent (repo root vs.
     * backend/ vs. backend/adapter/, where {@code spring-boot:run} starts).
     */
    static java.util.Optional<java.nio.file.Path> findGtfsDir(String configured) {
        var path = java.nio.file.Path.of(configured);
        for (var candidate : new java.nio.file.Path[] {path, java.nio.file.Path.of("..").resolve(path),
                java.nio.file.Path.of("../..").resolve(path)}) {
            if (java.nio.file.Files.isRegularFile(candidate.resolve(GtfsFile.CALENDAR_DATES.fileName()))
                    || java.nio.file.Files.isRegularFile(candidate.resolve(GtfsFile.CALENDAR.fileName()))) {
                return java.util.Optional.of(candidate.toAbsolutePath().normalize());
            }
        }
        return java.util.Optional.empty();
    }

    @Bean
    PositionSource positionSource(KiedyProperties p, Clock clock) {
        if (p.ztmApiKey() == null || p.ztmApiKey().isBlank()) {
            throw new IllegalStateException("ZTM_API_KEY is not set (environment variable or .env)");
        }
        return new LivePositionSource(p.ztmApiUrl(), p.ztmApiKey(), p.gtfsRtUrl(), Set.copyOf(p.lines()), clock);
    }

    @Bean
    ParkingSource parkingSource(KiedyProperties p) {
        return new LiveParkingSource(p.parking().url(), p.ztmApiKey());
    }

    /** Page requests read through their own small pool with a statement timeout (kiedy.web). */
    @Bean(destroyMethod = "close")
    WebDatabase webDatabase(KiedyProperties p, @Value("${spring.datasource.url}") String url,
                            @Value("${spring.datasource.username}") String user,
                            @Value("${spring.datasource.password}") String password) {
        return new WebDatabase(url, user, password, p.web().dbPool(), p.web().statementTimeout());
    }

    @Bean
    ParkingStore parkingStore(JdbcTemplate jdbc, WebDatabase web) {
        return new JdbcParkingStore(jdbc, web.jdbc());
    }

    @Bean
    TimetableArchive timetableArchive(JdbcTemplate jdbc) {
        return new JdbcTimetableArchive(jdbc);
    }

    @Bean
    TimetableAhead timetableAhead(KiedyProperties p, TimetableSource timetables, TimetableArchive archive,
                                  Clock clock) {
        return new TimetableAhead(timetables, archive, clock, p.timetableDaysAhead());
    }

    @Bean
    ObservationStore observationStore(JdbcTemplate jdbc, WebDatabase web) {
        return new JdbcObservationStore(jdbc, web.jdbc());
    }

    /**
     * The one place to plug in a model: the segment model of stage 3 (PLAN.md, "Model odcinków"). It reads through
     * Spring's pool, not the page pool: the day's typical times are one long query (cached for the day) that the page
     * pool's statement timeout could cancel on every request, and the model runs at most two queries at a time.
     */
    @Bean
    Forecaster forecaster(KiedyProperties p, JdbcTemplate jdbc) {
        return new SegmentForecaster(new JdbcSegmentHistory(jdbc), p.forecastSettings());
    }

    @Bean
    ForecastStore forecastStore(JdbcTemplate jdbc) {
        return new JdbcForecastStore(jdbc);
    }

    @Bean
    RideHistory rideHistory(WebDatabase web) {
        return new JdbcRideHistory(web.jdbc());
    }

    /** The trip planner's own reading of the feed: all lines, the metro too, whichever are collected. */
    @Bean
    NetworkSource networkSource(GtfsDownloader downloader) {
        return new GtfsNetworkSource(downloader.target());
    }

    @Bean
    TimetableView timetableView(WebDatabase web) {
        return new JdbcTimetableView(web.jdbc());
    }

    /** Keeps the last 1500 log lines in memory for the diagnostics page. */
    @Bean
    LogBook logBook() {
        return MemoryLogBook.installOnRootLogger(1500);
    }

    @Bean
    StoreStats storeStats(WebDatabase web) {
        return new JdbcStoreStats(web.jdbc());
    }

    @Bean
    SegmentHeatStore segmentHeatStore(WebDatabase web, Clock clock) {
        return new JdbcSegmentHeat(web.jdbc(), clock);
    }

    /** Filled through Spring's pool: it writes, and building a long history outlasts the page pool's timeout. */
    @Bean
    SegmentCrossingStore segmentCrossingStore(JdbcTemplate jdbc) {
        return new JdbcSegmentCrossings(jdbc);
    }

    @Bean
    FleetHistory fleetHistory(WebDatabase web) {
        return new JdbcFleetHistory(web.jdbc());
    }

    @Bean
    LiveTracking liveTracking(KiedyProperties p, TimetableSource timetables, TimetableArchive archive,
                              PositionSource positions, ObservationStore store, Clock clock) {
        return new LiveTracking(new ArchivingTimetableSource(timetables, archive), positions, store, clock,
                p.windows(), p.filterSettings(), p.trackerSettings());
    }
}
