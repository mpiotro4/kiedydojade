package pl.kiedydojade.adapter.db.bus;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import pl.kiedydojade.adapter.cityapi.bus.RecordingPositionSource;
import pl.kiedydojade.adapter.db.timetable.JdbcTimetableArchive;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.domain.bus.FilterSettings;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.enums.Language;
import pl.kiedydojade.domain.enums.Message;
import pl.kiedydojade.core.bus.tracking.Processor;
import pl.kiedydojade.core.bus.tracking.ReadingFilter;
import pl.kiedydojade.support.TestData;

/** The real PostgreSQL/PostGIS: Flyway migrations, inserting observations, the agreement query. Needs Docker. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcObservationStoreTest {
    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    static JdbcTemplate jdbc;
    static List<Observation> observations = new ArrayList<>();

    @BeforeAll
    static void migrateAndReplay() {
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(ds);

        var tt = new GtfsTimetableSource(TestData.gtfs(), List.of("134")).forDay(java.time.LocalDate.of(2026, 12, 6));
        var processor = new Processor(tt, TrackerSettings.defaults(), new ReadingFilter(FilterSettings.defaults()));
        var source = new RecordingPositionSource(TestData.replay("134_1236-1242"), Set.of("134"));
        while (source.hasNext()) {
            observations.addAll(processor.process(source.fetch()));
        }
    }

    @Test
    void savesObservationsOnceAndAnswersTheAgreementQuery() {
        var store = new JdbcObservationStore(jdbc);
        assertThat(observations).hasSize(45);
        store.save(observations);
        store.save(observations);   // the same vehicle and GPS time again: ignored
        // 45 observations, but bus 1918 repeats one GPS reading (a gps_jump) with the same GPS time: stored once

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM positions", Integer.class)).isEqualTo(44);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT matcher_version) FROM positions", Integer.class)).isEqualTo(1);
        // the point is stored as lon/lat in WGS 84
        assertThat(jdbc.queryForObject("SELECT ST_SRID(geom) FROM positions LIMIT 1", Integer.class)).isEqualTo(4326);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM positions WHERE ST_Y(geom) BETWEEN 52 AND 53 AND ST_X(geom) BETWEEN 20 AND 22",
                Integer.class)).isEqualTo(44);
        // texts are stored in English only, whatever language the pages speak
        assertThat(jdbc.queryForList("SELECT DISTINCT match_reason FROM positions WHERE match_reason IS NOT NULL",
                String.class)).containsExactly(Message.DIRECTION_UNCONFIRMED.text(Language.EN));

        var stats = store.agreement(null);
        // as in the Python reference: 43 matched readings with a GTFS-RT trip, 2 of them disagree (bus 1918)
        assertThat(stats.counts().total()).isEqualTo(43);
        assertThat(stats.counts().both()).isEqualTo(43);
        assertThat(stats.counts().disagree()).isEqualTo(2);
        assertThat(stats.mismatches()).hasSize(1);
        assertThat(stats.mismatches().getFirst().vehicle()).isEqualTo("1918");
        assertThat(stats.filterCounts()).extracting(c -> c.filterStatus() + ":" + c.n())
                .containsExactlyInAnyOrder("ok:43", "gps_jump:1");

        assertThat(store.agreement(Instant.parse("2030-01-01T00:00:00Z")).counts().total()).isZero();
    }

    @Test
    void storesStopPassagesOnceAndTheDaysTimetableTheyCanBeReadAgainst() {
        var store = new JdbcObservationStore(jdbc);
        store.save(observations);
        store.save(observations);   // again: the first measurement of each stop stays

        var day = java.time.LocalDate.of(2026, 12, 6);
        var tt = new GtfsTimetableSource(TestData.gtfs(), List.of("134")).forDay(day);
        var today = tt.trips().stream().filter(t -> t.serviceDate().equals(day)).toList();
        var archive = new JdbcTimetableArchive(jdbc);
        archive.save(day, today);
        archive.save(day, today);   // replaced, not duplicated

        long passages = observations.stream().mapToLong(o -> o.passages().size()).sum();
        assertThat(passages).isPositive();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stop_passages", Long.class)).isEqualTo(passages);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM timetable_trips", Integer.class)).isEqualTo(today.size());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM timetable_stop_times", Integer.class))
                .isEqualTo(today.stream().mapToInt(t -> t.stops().size()).sum());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stop_passages WHERE match_status IS NULL", Long.class))
                .isZero();   // every measurement says how sure the trip match was
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM timetable_trips WHERE service_id = ''", Integer.class))
                .isZero();   // and every trip says which kind of day it belongs to
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM stop_passages p JOIN timetable_stop_times s
                  ON s.service_date = p.service_date AND s.trip_id = p.trip_id AND s.seq = p.seq
                 WHERE p.stop_id = s.stop_id""", Long.class)).isEqualTo(passages);
    }
}
