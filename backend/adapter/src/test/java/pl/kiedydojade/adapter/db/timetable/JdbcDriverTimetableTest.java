package pl.kiedydojade.adapter.db.timetable;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** The driver app's queries on the real database: a brigade with one saved and one missing shape. Needs Docker. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcDriverTimetableTest {
    static final LocalDate DAY = LocalDate.parse("2026-12-06");

    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    static JdbcDriverTimetable timetable;

    @BeforeAll
    static void load() {
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(ds);
        jdbc.execute("""
                INSERT INTO timetable_trips VALUES
                 ('2026-12-06','t2','134','004','1','Metro','v','missing',now(),'NdS'),
                 ('2026-12-06','t1','134','004','0','Olesin','v','saved',now(),'NdS'),
                 ('2026-12-06','t3','134','005','0','Olesin','v','saved',now(),'NdS'),
                 ('2026-12-07','t4','134','004','0','Olesin','v','saved',now(),'PcS')""");
        jdbc.execute("""
                INSERT INTO timetable_stop_times
                SELECT service_date, trip_id, n, 's' || n, 'S 0' || n, 52.0 + n * 0.01, 21.0,
                       service_date + time '10:00' + right(trip_id, 1)::int * interval '1 hour' + n * interval '10 minutes',
                       service_date + time '10:00' + right(trip_id, 1)::int * interval '1 hour' + n * interval '10 minutes',
                       n * 1112, false
                FROM timetable_trips, generate_series(0, 2) n""");
        jdbc.execute("INSERT INTO timetable_shapes VALUES ('saved', '[[52.0,21.0,0],[52.005,21.001,560],[52.02,21.0,2224]]')");
        timetable = new JdbcDriverTimetable(jdbc);
    }

    @Test
    void brigadesOfTheDayWithTheirHours() {
        var brigades = timetable.brigades("134", DAY);
        assertThat(brigades).extracting(b -> b.brigade()).containsExactly("004", "005");
        assertThat(brigades.getFirst().trips()).isEqualTo(2);
        assertThat(brigades.getFirst().end()).isAfter(brigades.getFirst().start().plusSeconds(3600));
        assertThat(timetable.brigades("999", DAY)).isEmpty();
    }

    @Test
    void theBrigadesTripsByTimeEachWithAShape() {
        var day = timetable.day("134", "004", DAY);
        var trips = day.brigadeTrips("134", "004");
        assertThat(trips).extracting(t -> t.tripId()).containsExactly("t1", "t2");
        assertThat(trips.getFirst().stops()).hasSize(3);
        assertThat(day.shapes().get("saved").alongM()).containsExactly(0, 560, 2224);
        assertThat(day.shapes().get("missing").lengthM()).isEqualTo(2224);   // through its stops
        assertThat(timetable.day("134", "999", DAY).trips()).isEmpty();
    }
}
