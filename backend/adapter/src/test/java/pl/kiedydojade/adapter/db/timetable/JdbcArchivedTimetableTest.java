package pl.kiedydojade.adapter.db.timetable;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.support.TestData;

/** A day saved to the archive reads back as the same timetable. Needs Docker. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcArchivedTimetableTest {
    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    @Test
    void aSavedDayReadsBackWithItsStopsAndShapes() {
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(ds);

        var day = LocalDate.of(2026, 12, 6);
        var feed = new GtfsTimetableSource(TestData.gtfs(), List.of("134")).forDay(day);
        var trips = feed.trips().stream().filter(t -> t.serviceDate().equals(day)).toList();
        new JdbcTimetableArchive(jdbc).save(day, trips, feed.shapes());

        var back = new JdbcArchivedTimetable(jdbc).forDay(day);

        assertThat(back.trips()).hasSameSizeAs(trips);
        var some = trips.getFirst();
        var read = back.trips().stream().filter(t -> t.equals(some)).findFirst().orElseThrow();
        assertThat(read.stops()).hasSameSizeAs(some.stops());
        assertThat(read.start()).isEqualTo(some.start());
        assertThat(read.brigade()).isEqualTo(some.brigade());
        assertThat(back.shapes()).containsKey(some.shapeId());
        assertThat(new JdbcArchivedTimetable(jdbc).forDay(day.plusDays(30)).trips()).isEmpty();
    }
}
