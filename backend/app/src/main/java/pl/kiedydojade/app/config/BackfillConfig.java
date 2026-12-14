package pl.kiedydojade.app.config;

import java.time.LocalDate;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import pl.kiedydojade.adapter.db.timetable.JdbcArchivedTimetable;
import pl.kiedydojade.adapter.db.bus.JdbcBackfillStore;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.bus.port.BackfillStore;
import pl.kiedydojade.core.timetable.port.TimetableSource;
import pl.kiedydojade.core.bus.tracking.Backfill;

/**
 * The one-off "match stored positions again" run: {@code java -jar app.jar --kiedy.backfill.day=2026-12-11}.
 * It starts only what it needs (database, timetable): no web server, no scheduled jobs, no migrations and no
 * API keys, and it exits when done. Without {@code --kiedy.backfill.apply=true} it only reports.
 */
@Configuration
@Profile("backfill")
@EnableAutoConfiguration
@EnableConfigurationProperties(KiedyProperties.class)
public class BackfillConfig {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(BackfillConfig.class);

    /** Runs the backfill described by the command line and returns; the caller then ends the process. */
    public static void run(String[] args) {
        new SpringApplicationBuilder(BackfillConfig.class)
                .web(WebApplicationType.NONE)
                .profiles("backfill")
                .properties("spring.flyway.enabled=false")   // never change the schema from here
                .run(args)
                .close();
    }

    /** Whether the command line asks for a backfill. */
    public static boolean requested(String[] args) {
        for (String a : args) {
            if (a.startsWith("--kiedy.backfill.day=")) {
                return true;
            }
        }
        return false;
    }

    /**
     * The timetable the app saved for that day (past days are no longer in the feed); the feed on disk only for a
     * day the archive does not have. This run must not download anything.
     */
    @Bean
    TimetableSource timetableSource(KiedyProperties p, JdbcTemplate jdbc) {
        var archived = new JdbcArchivedTimetable(jdbc);
        var feed = Wiring.findGtfsDir(p.gtfsDir()).map(dir -> new GtfsTimetableSource(dir, p.lines()));
        return day -> {
            var tt = archived.forDay(day);
            if (tt.trips().stream().anyMatch(t -> t.serviceDate().equals(day))) {
                return tt;
            }
            log.info("No archived timetable of {}: using the GTFS feed on disk", day);
            return feed.map(f -> f.forDay(day)).orElse(tt);
        };
    }

    @Bean
    BackfillStore backfillStore(JdbcTemplate jdbc) {
        return new JdbcBackfillStore(jdbc);
    }

    @Bean
    BackfillRunner backfillRunner(KiedyProperties p, TimetableSource timetables, BackfillStore store, Environment env) {
        LocalDate day = LocalDate.parse(env.getRequiredProperty("kiedy.backfill.day"));
        LocalDate to = env.containsProperty("kiedy.backfill.to") ? LocalDate.parse(env.getRequiredProperty("kiedy.backfill.to")) : day;
        boolean apply = env.getProperty("kiedy.backfill.apply", Boolean.class, false);
        return new BackfillRunner(timetables, store, new Backfill(p.trackerSettings()), day, to, apply);
    }
}
