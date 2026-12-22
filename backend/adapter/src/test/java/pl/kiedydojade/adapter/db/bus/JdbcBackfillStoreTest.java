package pl.kiedydojade.adapter.db.bus;

import static org.assertj.core.api.Assertions.assertThat;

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
import pl.kiedydojade.domain.enums.FilterVerdict;
import pl.kiedydojade.domain.enums.MatchStatus;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.bus.Status;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.domain.bus.Note;
import pl.kiedydojade.domain.enums.Message;

/** Reading stored positions and writing better matches back, on the real PostgreSQL/PostGIS. Needs Docker. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcBackfillStoreTest {
    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    private static final Instant T0 = Instant.parse("2026-12-06T11:00:00Z");

    static JdbcTemplate jdbc;

    @BeforeAll
    static void migrate() {
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(ds);
    }

    private static Trip trip() {
        var stops = List.of(new StopTime(0, "a", "A", 52.25, 20.95, T0, T0, 0, false),
                new StopTime(1, "b", "B", 52.25, 20.96, T0.plusSeconds(120), T0.plusSeconds(120), 700, false));
        return new Trip("2026-12-06:T1", "134", LocalDate.of(2026, 12, 6), "S", "1", "0", "East", "V", "S1", stops);
    }

    private static Observation unmatched(int sec) {
        var r = new Reading("V1", "134", "1", T0.plusSeconds(sec), 52.25, 20.95 + sec / 6000.0);
        return new Observation(r.time(), r, FilterVerdict.OK, Status.unmatched(Note.of(Message.NO_MATCHING_TRIP)), null, 2);
    }

    private static Observation matched(Observation before) {
        var st = new Status(MatchStatus.CONFIRMED, Note.NONE, trip(), 100.0, 3.0, null, null, 0.5, Note.NONE);
        return new Observation(before.fetchedAt(), before.reading(), FilterVerdict.OK, st, null, 3);
    }

    @Test
    void readsFilteredRowsInOrderAndRewritesOnlyRowsWithoutATrip() {
        var store = new JdbcObservationStore(jdbc);
        var first = unmatched(0);
        var second = unmatched(15);
        var alreadyMatched = matched(unmatched(30));
        store.save(List.of(first, second, alreadyMatched));

        var backfill = new JdbcBackfillStore(jdbc);
        var rows = backfill.positions(T0, T0.plusSeconds(3600));
        assertThat(rows).extracting(p -> p.reading().time()).containsExactly(T0, T0.plusSeconds(15), T0.plusSeconds(30));
        assertThat(rows).extracting(p -> p.ourTripId()).containsExactly(null, null, "2026-12-06:T1");
        assertThat(rows.getFirst().reading().lat()).isEqualTo(52.25);
        assertThat(backfill.positions(T0.plusSeconds(3600), T0.plusSeconds(7200))).isEmpty();

        // the better match of the first two, and of the third (which is already matched: must not change)
        int changed = backfill.apply(List.of(matched(first), matched(second), matched(alreadyMatched)), List.of());

        assertThat(changed).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT our_trip_id FROM positions WHERE vehicle = 'V1' ORDER BY gps_time", String.class))
                .containsExactly("2026-12-06:T1", "2026-12-06:T1", "2026-12-06:T1");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM positions WHERE matcher_version = 3 AND match_status = 'confirmed'",
                Integer.class)).isEqualTo(3);   // two rewritten, the third was stored as 3 already
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM positions WHERE matcher_version = 2", Integer.class)).isZero();
    }
}
