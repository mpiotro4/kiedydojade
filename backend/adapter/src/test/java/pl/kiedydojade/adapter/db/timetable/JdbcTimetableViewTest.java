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

/** The timetable page's board on the real database: one trip of three stops, measured at all of them. Needs Docker. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcTimetableViewTest {
    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    static JdbcTimetableView view;

    @BeforeAll
    static void load() {
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(ds);
        jdbc.execute("INSERT INTO timetable_trips VALUES ('2026-12-06','t1','134','004','0','Olesin','v','s',now(),'PcS')");
        jdbc.execute("""
                INSERT INTO timetable_stop_times VALUES
                 ('2026-12-06','t1',1,'a','A 01',52.0,21.0,'2026-12-06 11:00+00','2026-12-06 11:00+00',0,false),
                 ('2026-12-06','t1',2,'b','B 01',52.1,21.2,'2026-12-06 11:10+00','2026-12-06 11:11+00',100,false),
                 ('2026-12-06','t1',3,'c','C 01',52.2,21.4,'2026-12-06 11:20+00','2026-12-06 11:20+00',200,false)""");
        jdbc.execute("""
                INSERT INTO stop_passages (service_date, trip_id, seq, line, direction_id, brigade, vehicle, stop_id,
                                           scheduled, actual, delay_min, method, matcher_version)
                VALUES ('2026-12-06','t1',1,'134','0','004','1710','a','2026-12-06 11:00+00','2026-12-06 11:01+00',1,'dwell',1),
                       ('2026-12-06','t1',2,'134','0','004','1710','b','2026-12-06 11:11+00','2026-12-06 11:14+00',3,'dwell',1)""");
        jdbc.execute("""
                INSERT INTO forecasts (issued_at, service_date, trip_id, seq, model_version, predicted, p10, p90)
                VALUES ('2026-12-06 10:59+00','2026-12-06','t1',2,'m','2026-12-06 11:12+00','2026-12-06 11:11+00','2026-12-06 11:13+00')""");
        view = new JdbcTimetableView(jdbc);
    }

    @Test
    void aMeasuredPassCarriesItsStoredForecastAndTheDelayTheTripStartedWith() {
        var a = view.arrivals("134", "0", "b", LocalDate.parse("2026-12-06")).getFirst();
        assertThat(a.vehicle()).isEqualTo("1710");
        assertThat(a.kept().model()).isEqualTo("m");
        assertThat(a.start().stopName()).isEqualTo("A 01");
        assertThat(a.start().delayMin()).isEqualTo(1.0);
        assertThat(a.start().whole()).isTrue();
    }

    @Test
    void theFirstStopHasNothingBeforeIt() {
        assertThat(view.arrivals("134", "0", "a", LocalDate.parse("2026-12-06")).getFirst().start()).isNull();
        assertThat(view.arrivals("134", "0", "c", LocalDate.parse("2026-12-06")).getFirst().start()).isNull();
    }
}
