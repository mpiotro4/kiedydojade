package pl.kiedydojade.adapter.db.heatmap;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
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
import pl.kiedydojade.domain.heatmap.HeatFilter;
import pl.kiedydojade.domain.heatmap.SegmentHeat;

/** The heatmap's query on the real PostgreSQL/PostGIS. Needs Docker. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcSegmentHeatTest {
    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);
    private static final LocalDate SATURDAY = LocalDate.of(2026, 12, 5);
    /** 08:00 in Warsaw: half hour 16. */
    private static final Instant MONDAY_8 = Instant.parse("2026-12-07T07:00:00Z");
    private static final Instant MONDAY_14 = Instant.parse("2026-12-07T13:00:00Z");
    private static final Instant SATURDAY_8 = Instant.parse("2026-12-05T07:00:00Z");

    static JdbcTemplate jdbc;
    static JdbcSegmentHeat heat;

    @BeforeAll
    static void setUp() {
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(ds);
        heat = new JdbcSegmentHeat(jdbc, Clock.systemUTC());

        // Monday 8:00: a -> b in 150 s and 210 s, b -> c in 150 s. Monday 14:00 (line 326): a -> b in 90 s.
        // Saturday 8:00: a -> b in 300 s. The timetable gives every segment 120 s.
        trip(MONDAY, "m1", "134", "2026-12-07:PcS", MONDAY_8, "a", "b", "c");
        passages(MONDAY, "m1", "134", MONDAY_8, 0, 150, 300);
        trip(MONDAY, "m2", "134", "2026-12-07:PcS", MONDAY_8, "a", "b");
        passages(MONDAY, "m2", "134", MONDAY_8, 0, 210);
        trip(MONDAY, "m3", "326", "2026-12-07:PcS", MONDAY_14, "a", "b");
        passages(MONDAY, "m3", "326", MONDAY_14, 0, 90);
        trip(SATURDAY, "s1", "134", "2026-12-05:SbS", SATURDAY_8, "a", "b");
        passages(SATURDAY, "s1", "134", SATURDAY_8, 0, 300);

        new JdbcSegmentCrossings(jdbc).refresh(MONDAY.plusDays(1));
    }

    private static void trip(LocalDate day, String id, String line, String serviceId, Instant start, String... stops) {
        jdbc.update("""
                INSERT INTO timetable_trips (service_date, trip_id, line, brigade, direction_id, headsign, variant,
                                             shape_id, service_id)
                VALUES (?, ?, ?, '1', '0', 'X', 'V', 'S', ?)""", day, id, line, serviceId);
        for (int i = 0; i < stops.length; i++) {
            var at = Timestamp.from(start.plusSeconds(120L * i));
            jdbc.update("""
                    INSERT INTO timetable_stop_times (service_date, trip_id, seq, stop_id, stop_name, stop_lat, stop_lon,
                                                      arrival, departure, along_m, request_stop)
                    VALUES (?, ?, ?, ?, ?, 52.2, 21.0, ?, ?, ?, false)""",
                    day, id, i + 1, stops[i], stops[i], at, at, 500.0 * i);
        }
    }

    /** {@code actualS}: when the trip passed each of its stops, seconds after {@code start}. */
    private static void passages(LocalDate day, String trip, String line, Instant start, int... actualS) {
        String[] stops = {"a", "b", "c"};
        for (int i = 0; i < actualS.length; i++) {
            jdbc.update("""
                    INSERT INTO stop_passages (service_date, trip_id, seq, line, direction_id, brigade, vehicle, stop_id,
                                               scheduled, actual, delay_min, method, matcher_version, match_status)
                    VALUES (?, ?, ?, ?, '0', '1', 'V1', ?, ?, ?, 0, 'dwell', 2, 'confirmed')""",
                    day, trip, i + 1, line, stops[i], Timestamp.from(start.plusSeconds(120L * i)),
                    Timestamp.from(start.plusSeconds(actualS[i])));
        }
    }

    private static SegmentHeat row(List<SegmentHeat> rows, String from, String to) {
        return rows.stream().filter(r -> r.fromStop().equals(from) && r.toStop().equals(to)).findFirst()
                .orElseThrow(() -> new AssertionError("no row " + from + ">" + to));
    }

    @Test
    void theWindowAgainstTheWholeDayOfTheSameDays() {
        var rows = heat.heat(new HeatFilter(SATURDAY, MONDAY.plusDays(1), "weekday", 16, 18, null));
        var ab = row(rows, "a", "b");
        assertThat(ab.count()).isEqualTo(2);
        assertThat(ab.medianS()).isEqualTo(180.0);
        assertThat(ab.scheduledS()).isEqualTo(120.0);
        assertThat(ab.typicalCount()).isEqualTo(3);     // with 14:00, without Saturday
        assertThat(ab.typicalS()).isEqualTo(150.0);
        assertThat(row(rows, "b", "c").medianS()).isEqualTo(150.0);
    }

    @Test
    void segmentsNotCrossedInTheWindowAreLeftOut() {
        var rows = heat.heat(new HeatFilter(MONDAY, MONDAY.plusDays(1), "weekday", 20, 24, null));
        assertThat(rows).isEmpty();
    }

    @Test
    void oneLineOnly() {
        var rows = heat.heat(new HeatFilter(MONDAY, MONDAY.plusDays(1), null, 0, 48, "326"));
        assertThat(rows).hasSize(1);
        assertThat(row(rows, "a", "b").medianS()).isEqualTo(90.0);
    }

    @Test
    void anotherRefreshBuildsOnlyTheDaysNotOverAndDoesNotDoubleThem() {
        // from Saturday, the first passage, to the 8th: only the 7th and 8th were not over when built
        assertThat(new JdbcSegmentCrossings(jdbc).refresh(MONDAY.plusDays(1))).isEqualTo(2);
        var rows = heat.heat(new HeatFilter(SATURDAY, MONDAY.plusDays(1), "weekday", 16, 18, null));
        assertThat(row(rows, "a", "b").typicalCount()).isEqualTo(3);
    }

    @Test
    void theRangeOfTheWindow() {
        var ab = row(heat.heat(new HeatFilter(MONDAY, MONDAY.plusDays(1), "weekday", 16, 18, null)), "a", "b");
        assertThat(ab.p10S()).isEqualTo(156.0);     // 150 and 210, interpolated
        assertThat(ab.p90S()).isEqualTo(204.0);
    }

    @Test
    void saturdaysOnly() {
        var rows = heat.heat(new HeatFilter(SATURDAY, MONDAY.plusDays(1), "saturday", 16, 17, null));
        assertThat(rows).hasSize(1);
        assertThat(row(rows, "a", "b").medianS()).isEqualTo(300.0);
    }
}
