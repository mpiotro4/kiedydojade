package pl.kiedydojade.adapter.db.forecast;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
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
import pl.kiedydojade.domain.forecast.SegmentStats;

/** The segment model's and the backtest's queries on the real PostgreSQL/PostGIS. Needs Docker. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcSegmentHistoryTest {
    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);
    private static final LocalDate SATURDAY = LocalDate.of(2026, 12, 5);
    /** 08:00 in Warsaw: half hour 16. */
    private static final Instant MONDAY_8 = Instant.parse("2026-12-07T07:00:00Z");
    private static final Instant SATURDAY_8 = Instant.parse("2026-12-05T07:00:00Z");

    static JdbcTemplate jdbc;
    static JdbcSegmentHistory history;

    @BeforeAll
    static void setUp() {
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(ds);
        history = new JdbcSegmentHistory(jdbc);

        // Monday: a -> b in 150 s, b -> c in 150 s. Saturday: a -> b in 300 s.
        trip(MONDAY, "m1", "2026-12-07:PcS", MONDAY_8, new String[] {"a", "b", "c"});
        passage(MONDAY, "m1", 1, "a", MONDAY_8, 0);
        passage(MONDAY, "m1", 2, "b", MONDAY_8, 150);
        passage(MONDAY, "m1", 3, "c", MONDAY_8, 300);
        trip(SATURDAY, "s1", "2026-12-05:SbS", SATURDAY_8, new String[] {"a", "b"});
        passage(SATURDAY, "s1", 1, "a", SATURDAY_8, 0);
        passage(SATURDAY, "s1", 2, "b", SATURDAY_8, 300);
    }

    private static void trip(LocalDate day, String id, String serviceId, Instant start, String[] stops) {
        jdbc.update("""
                INSERT INTO timetable_trips (service_date, trip_id, line, brigade, direction_id, headsign, variant,
                                             shape_id, service_id)
                VALUES (?, ?, '134', '1', '0', 'X', 'V', 'S', ?)""", day, id, serviceId);
        for (int i = 0; i < stops.length; i++) {
            var at = Timestamp.from(start.plusSeconds(120L * i));
            jdbc.update("""
                    INSERT INTO timetable_stop_times (service_date, trip_id, seq, stop_id, stop_name, stop_lat, stop_lon,
                                                      arrival, departure, along_m, request_stop)
                    VALUES (?, ?, ?, ?, ?, 52.2, 21.0, ?, ?, ?, false)""",
                    day, id, i + 1, stops[i], stops[i], at, at, 500.0 * i);
        }
    }

    private static void passage(LocalDate day, String trip, int seq, String stop, Instant start, int actualS) {
        var sched = Timestamp.from(start.plusSeconds(120L * (seq - 1)));
        jdbc.update("""
                INSERT INTO stop_passages (service_date, trip_id, seq, line, direction_id, brigade, vehicle, stop_id,
                                           scheduled, actual, delay_min, method, matcher_version, match_status)
                VALUES (?, ?, ?, '134', '0', '1', 'V1', ?, ?, ?, 0, 'dwell', 2, 'confirmed')""",
                day, trip, seq, stop, sched, Timestamp.from(start.plusSeconds(actualS)));
    }

    private static SegmentStats row(List<SegmentStats> rows, String from, String to, String dayGroup, Integer slot) {
        return rows.stream().filter(r -> r.fromStop().equals(from) && r.toStop().equals(to)
                        && java.util.Objects.equals(r.dayGroup(), dayGroup) && java.util.Objects.equals(r.slot(), slot))
                .findFirst().orElseThrow(() -> new AssertionError("no row " + from + ">" + to + " " + dayGroup + " " + slot));
    }

    @Test
    void typicalTimesAtEveryLevelOfDetail() {
        var rows = history.typicalTimes(SATURDAY.minusDays(1), MONDAY.plusDays(1));
        assertThat(row(rows, "a", "b", "weekday", 16).medianS()).isEqualTo(150.0);
        assertThat(row(rows, "a", "b", "saturday", 16).medianS()).isEqualTo(300.0);
        var anyDay = row(rows, "a", "b", null, 16);
        assertThat(anyDay.count()).isEqualTo(2);
        assertThat(anyDay.medianS()).isEqualTo(225.0);
        assertThat(row(rows, "a", "b", "weekday", null).count()).isEqualTo(1);
        assertThat(row(rows, "a", "b", null, null).count()).isEqualTo(2);
        assertThat(row(rows, "b", "c", null, null).medianS()).isEqualTo(150.0);
    }

    @Test
    void typicalTimesLeaveOutTheDayItself() {
        var rows = history.typicalTimes(SATURDAY, MONDAY);
        assertThat(rows).allMatch(r -> r.fromStop().equals("a") && r.toStop().equals("b"));
        assertThat(row(rows, "a", "b", null, null).medianS()).isEqualTo(300.0);
    }

    @Test
    void crossingsEndedInTheWindow() {
        var c = history.crossings(MONDAY_8.plusSeconds(100), MONDAY_8.plusSeconds(200));
        assertThat(c).hasSize(1);
        assertThat(c.getFirst().fromStop()).isEqualTo("a");
        assertThat(c.getFirst().travelS()).isEqualTo(150.0);
    }

    @Test
    void measuredTripsOfADayWithTheirPassages() {
        var trips = new JdbcMeasuredTrips(jdbc).ofDay(MONDAY);
        assertThat(trips).hasSize(1);
        var t = trips.getFirst();
        assertThat(t.tripId()).isEqualTo("m1");
        assertThat(t.stops()).extracting(s -> s.stopId()).containsExactly("a", "b", "c");
        assertThat(t.stops().get(1).actual()).isEqualTo(MONDAY_8.plusSeconds(150));
        assertThat(new JdbcMeasuredTrips(jdbc).ofDay(MONDAY.plusDays(1))).isEmpty();
    }

    @Test
    void dayTypeFromTheStoredTimetable() {
        assertThat(history.dayType(MONDAY)).contains("PcS");
        assertThat(history.dayType(SATURDAY)).contains("SbS");
        assertThat(history.dayType(MONDAY.plusDays(1))).isEmpty();
    }
}
