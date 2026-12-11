package pl.kiedydojade.adapter.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** The segments and segment_traversals views (V6), on the real PostgreSQL/PostGIS. Needs Docker. */
@Testcontainers(disabledWithoutDocker = true)
class SegmentViewsTest {
    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    private static final LocalDate DAY = LocalDate.of(2026, 12, 7);
    private static final Instant T0 = Instant.parse("2026-12-07T07:00:00Z");

    static JdbcTemplate jdbc;

    @BeforeAll
    static void setUp() {
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(ds);

        // Line 134 calls at a, b, c (seq 0, 5, 10: not contiguous). Line 326 shares a -> b, then turns off to d.
        // Line 400 (express) skips b: its segment is a -> c.
        trip("134-1", "134", "2026-12-07:PcS", new String[] {"a", "b", "c"}, new int[] {0, 5, 10});
        trip("326-1", "326", "2026-12-07:PcS", new String[] {"a", "b", "d"}, new int[] {0, 1, 2});
        trip("400-1", "400", "2026-12-07:PcS", new String[] {"a", "c"}, new int[] {0, 1});

        passage("134-1", "134", 0, "a", 0, 0, "confirmed");
        passage("134-1", "134", 5, "b", 120, 150, "confirmed");    // 150 s on a -> b
        passage("134-1", "134", 10, "c", 240, 300, "confirmed");   // 150 s on b -> c
        passage("326-1", "326", 0, "a", 600, 610, "confirmed");
        passage("326-1", "326", 1, "b", 700, 700, "tentative");    // tentative: no crossing a -> b for 326
        passage("400-1", "400", 0, "a", 900, 900, "confirmed");    // c not measured: no crossing a -> c
    }

    private static void trip(String id, String line, String serviceId, String[] stops, int[] seqs) {
        jdbc.update("""
                INSERT INTO timetable_trips (service_date, trip_id, line, brigade, direction_id, headsign, variant,
                                             shape_id, service_id)
                VALUES (?, ?, ?, '1', '0', 'X', 'V', 'S', ?)""", DAY, id, line, serviceId);
        for (int i = 0; i < stops.length; i++) {
            var at = Timestamp.from(T0.plusSeconds(120L * i));
            jdbc.update("""
                    INSERT INTO timetable_stop_times (service_date, trip_id, seq, stop_id, stop_name, stop_lat, stop_lon,
                                                      arrival, departure, along_m, request_stop)
                    VALUES (?, ?, ?, ?, ?, 52.2, 21.0, ?, ?, ?, false)""",
                    DAY, id, seqs[i], stops[i], stops[i], at, at, 500.0 * i);
        }
    }

    private static void passage(String trip, String line, int seq, String stop, int schedS, int actualS, String status) {
        jdbc.update("""
                INSERT INTO stop_passages (service_date, trip_id, seq, line, direction_id, brigade, vehicle, stop_id,
                                           scheduled, actual, delay_min, method, matcher_version, match_status)
                VALUES (?, ?, ?, ?, '0', '1', 'V1', ?, ?, ?, ?, 'interpolated', 2, ?)""",
                DAY, trip, seq, line, stop, Timestamp.from(T0.plusSeconds(schedS)), Timestamp.from(T0.plusSeconds(actualS)),
                (actualS - schedS) / 60.0, status);
    }

    @Test
    void segmentsAreSharedByTheLinesThatDriveThem() {
        var rows = jdbc.queryForList("""
                SELECT from_stop || '>' || to_stop AS seg, array_to_string(lines, ',') AS lines, scheduled_trips, length_m
                FROM segments ORDER BY seg""");
        assertThat(rows).extracting(r -> r.get("seg") + " " + r.get("lines") + " " + r.get("scheduled_trips"))
                .containsExactly("a>b 134,326 2", "a>c 400 1", "b>c 134 1", "b>d 326 1");
        assertThat(rows).allSatisfy(r -> assertThat((Double) r.get("length_m")).isEqualTo(500.0));
    }

    @Test
    void traversalsAreConsecutiveConfirmedPassagesOfATrip() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT line, from_stop, to_stop, day_type, travel_s, scheduled_s, length_m
                FROM segment_traversals ORDER BY started_at""");
        assertThat(rows).extracting(r -> r.get("line") + " " + r.get("from_stop") + ">" + r.get("to_stop"))
                .containsExactly("134 a>b", "134 b>c");
        assertThat(rows).allSatisfy(r -> {
            assertThat(((Number) r.get("travel_s")).doubleValue()).isEqualTo(150.0);
            assertThat(((Number) r.get("scheduled_s")).doubleValue()).isEqualTo(120.0);
            assertThat(r.get("day_type")).isEqualTo("PcS");
            assertThat((Double) r.get("length_m")).isEqualTo(500.0);
        });
    }
}
