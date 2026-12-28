package pl.kiedydojade.adapter.db.planner;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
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

/** Past delays at a stop, on the real PostgreSQL/PostGIS. Needs Docker. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcRideHistoryTest {
    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    static JdbcRideHistory history;

    @BeforeAll
    static void data() {
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(ds);
        jdbc.execute("""
                INSERT INTO stop_passages (service_date, trip_id, seq, line, direction_id, brigade, vehicle, stop_id,
                                           scheduled, actual, delay_min, method, matcher_version)
                VALUES ('2026-12-04','a',1,'134','0','004','1710','s','2026-12-04 11:00+00','2026-12-04 11:01+00',1,'dwell',1),
                       ('2026-12-05','b',1,'134','0','004','1710','s','2026-12-05 11:00+00','2026-12-05 11:05+00',5,'dwell',1),
                       ('2026-12-05','c',1,'134','0','005','1711','s','2026-12-05 11:20+00','2026-12-05 11:22+00',2,'dwell',1),
                       ('2026-12-05','d',1,'134','1','006','1712','s','2026-12-05 11:00+00','2026-12-05 11:09+00',9,'dwell',1),
                       ('2026-12-05','e',1,'135','0','007','1713','s','2026-12-05 11:00+00','2026-12-05 11:08+00',8,'dwell',1),
                       ('2026-12-05','f',1,'134','0','008','1714','t','2026-12-05 11:00+00','2026-12-05 11:07+00',7,'dwell',1)""");
        history = new JdbcRideHistory(jdbc);
    }

    @Test
    void onlyTheSameLineDirectionStopAndTimeCount() {
        var at = List.of(Instant.parse("2026-12-04T11:00:00Z"), Instant.parse("2026-12-05T11:00:00Z"));

        assertThat(history.delays("134", "0", "s", at)).containsExactlyInAnyOrder(1.0, 5.0);
        assertThat(history.delays("134", "0", "nowhere", at)).isEmpty();
        assertThat(history.delays("134", "0", "s", List.of())).isEmpty();
    }
}
