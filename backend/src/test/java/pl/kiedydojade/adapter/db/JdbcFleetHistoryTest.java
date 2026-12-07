package pl.kiedydojade.adapter.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** The time selector's queries on the real database: one trip of three stops and one bus that drove it. Needs Docker. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcFleetHistoryTest {
    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    static JdbcFleetHistory history;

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
                INSERT INTO positions (fetched_at, vehicle, line, brigade, gps_time, geom, filter_status, our_trip_id,
                                       match_status, matcher_version)
                VALUES (now(),'1710','134','004','2026-12-06 11:15:00+00',ST_SetSRID(ST_MakePoint(21.21,52.11),4326),'ok','t1','confirmed',1),
                       (now(),'1710','134','004','2026-12-06 11:15:30+00',ST_SetSRID(ST_MakePoint(21.22,52.12),4326),'ok','t1','confirmed',1),
                       (now(),'1710','134','004','2026-12-06 11:16:00+00',ST_SetSRID(ST_MakePoint(21.23,52.13),4326),'ok','t1','confirmed',1),
                       (now(),'9999','134','010','2026-12-06 11:15:10+00',ST_SetSRID(ST_MakePoint(21.0,52.0),4326),'ok',NULL,'unmatched',1),
                       (now(),'8888','134','011','2026-12-06 10:00:00+00',ST_SetSRID(ST_MakePoint(21.0,52.0),4326),'ok',NULL,'unmatched',1),
                       (now(),'7777','134','005','2026-12-06 11:20:00+00',ST_SetSRID(ST_MakePoint(21.4,52.2),4326),'ok','t2','confirmed',1),
                       -- silent at the last stop of t1 without any passage recorded there (e.g. already handed to the next trip)
                       (now(),'6666','134','006','2026-12-06 11:20:00+00',ST_SetSRID(ST_MakePoint(21.4005,52.2002),4326),'ok','t1','confirmed',1)""");
        // bus 7777 drove trip t2 (stops a and b) to its last stop and waits there, its GPS silent
        jdbc.execute("INSERT INTO timetable_trips VALUES ('2026-12-06','t2','134','005','0','Olesin','v','s',now(),'PcS')");
        jdbc.execute("""
                INSERT INTO timetable_stop_times VALUES
                 ('2026-12-06','t2',1,'a','A 01',52.0,21.0,'2026-12-06 10:40+00','2026-12-06 10:40+00',0,false),
                 ('2026-12-06','t2',2,'c','C 01',52.2,21.4,'2026-12-06 11:19+00','2026-12-06 11:19+00',200,false)""");
        jdbc.execute("""
                INSERT INTO stop_passages (service_date, trip_id, seq, line, direction_id, brigade, vehicle, stop_id,
                                           scheduled, actual, delay_min, method, matcher_version)
                VALUES ('2026-12-06','t2',2,'134','0','005','7777','c','2026-12-06 11:19+00','2026-12-06 11:20+00',1,'arrival',1)""");
        history = new JdbcFleetHistory(jdbc);
    }

    @Test
    void recordedTakesEachVehiclesLastPositionAndTheDelayFromItsLastStop() {
        var buses = history.recordedAt(Instant.parse("2026-12-06T11:15:40Z"));
        assertThat(buses).extracting("vehicle").containsExactlyInAnyOrder("1710", "9999", "7777", "6666");   // not 8888: gone 75 min ago
        var bus = buses.stream().filter(b -> "1710".equals(b.vehicle())).findFirst().orElseThrow();
        assertThat(bus.lat()).isCloseTo(52.12, within(1e-9));   // the reading from 11:15:30, not the later one
        assertThat(bus.delayMin()).isEqualTo(3.0);
        assertThat(bus.lastStop()).isEqualTo("B 01");
        assertThat(bus.headsign()).isEqualTo("Olesin");
        var unmatched = buses.stream().filter(b -> "9999".equals(b.vehicle())).findFirst().orElseThrow();
        assertThat(unmatched.status()).isEqualTo("unmatched");
        assertThat(unmatched.delayMin()).isNull();
    }

    @Test
    void aBusWaitingAtTheTerminusStaysOnTheMapWithoutNewReadings() {
        var at25 = history.recordedAt(Instant.parse("2026-12-06T11:45:00Z"));   // 25 min after its last reading
        assertThat(at25).extracting("vehicle").contains("7777", "6666")   // 6666: no passage recorded, but it is at the stop
                .contains("9999");                                              // unmatched, silent at a terminus too
        assertThat(at25).filteredOn(b -> "1710".equals(b.vehicle())).isEmpty();   // a bus on the road, silent: gone
        var late = history.recordedAt(Instant.parse("2026-12-06T12:10:00Z"));      // 50 min: past the waiting limit
        assertThat(late).extracting("vehicle").doesNotContain("7777", "6666");
    }

    @Test
    void recordedIsEmptyBeforeTheFirstStoredPosition() {
        assertThat(history.recordedAt(Instant.parse("2026-12-06T11:13:00Z"))).isEmpty();
    }

    @Test
    void scheduledPlacesTheBusBetweenItsStopsByTime() {
        // 11:15 is halfway between leaving B (11:11) and reaching C (11:20)? 4 of 9 minutes
        var buses = history.scheduledAt(Instant.parse("2026-12-06T11:15:00Z"));
        var bus = buses.stream().filter(b -> "t1".equals(b.tripId())).findFirst().orElseThrow();
        assertThat(bus.vehicle()).isNull();
        assertThat(bus.lastStop()).isEqualTo("B 01");
        assertThat(bus.lat()).isCloseTo(52.1 + 0.1 * 4 / 9, within(1e-6));
        assertThat(bus.lon()).isCloseTo(21.2 + 0.2 * 4 / 9, within(1e-6));
        assertThat(history.scheduledAt(Instant.parse("2026-12-06T10:30:00Z"))).isEmpty();   // not started
        assertThat(history.scheduledAt(Instant.parse("2026-12-06T11:21:00Z"))).isEmpty();   // finished
    }
}
