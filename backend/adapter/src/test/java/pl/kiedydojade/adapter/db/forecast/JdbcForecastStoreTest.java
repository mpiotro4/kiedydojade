package pl.kiedydojade.adapter.db.forecast;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import pl.kiedydojade.domain.forecast.IssuedForecast;

/** The {@code forecasts} table on the real PostgreSQL. Needs Docker. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcForecastStoreTest {
    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    @Test
    void keepsEachForecastWithItsRangeOrWithoutOne() {
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(ds);
        var issued = Instant.parse("2026-12-07T09:00:00Z");
        var at = issued.plusSeconds(900);
        var store = new JdbcForecastStore(jdbc);
        store.save(List.of(
                new IssuedForecast(issued, LocalDate.of(2026, 12, 7), "t1", 4, "segments-v1", at, at.minusSeconds(60),
                        at.plusSeconds(120)),
                new IssuedForecast(issued, LocalDate.of(2026, 12, 7), "t1", 5, "timetable", at, null, null)));

        var rows = jdbc.queryForList("SELECT * FROM forecasts ORDER BY seq");
        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst().get("model_version")).isEqualTo("segments-v1");
        assertThat(((Timestamp) rows.getFirst().get("predicted")).toInstant()).isEqualTo(at);
        assertThat(((Timestamp) rows.getFirst().get("p90")).toInstant()).isEqualTo(at.plusSeconds(120));
        assertThat(rows.get(1).get("p10")).isNull();

        var ofTrip = store.ofTrip(LocalDate.of(2026, 12, 7), "t1");
        assertThat(ofTrip).extracting(IssuedForecast::seq).containsExactly(4, 5);
        assertThat(ofTrip.getFirst().p10()).isEqualTo(at.minusSeconds(60));
        assertThat(ofTrip.get(1).p10()).isNull();
        assertThat(store.ofTrip(LocalDate.of(2026, 12, 8), "t1")).isEmpty();
    }
}
