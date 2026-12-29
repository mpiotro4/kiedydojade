package pl.kiedydojade.adapter.db.bus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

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
                       (now(),'8888','134','011','2026-12-06 10:00:00+00',ST_SetSRID(ST_MakePoint(21.0,52.0),4326),'ok',NULL,'unmatched',1)""");
        // a second day whose trip has a stored shape: from B it goes north, then east to C
        jdbc.execute("INSERT INTO timetable_trips VALUES ('2026-12-07','t2','134','004','0','Olesin','v','curved',now(),'PcS')");
        jdbc.execute("""
                INSERT INTO timetable_stop_times VALUES
                 ('2026-12-07','t2',1,'a','A 01',52.0,21.0,'2026-12-07 11:00+00','2026-12-07 11:00+00',0,false),
                 ('2026-12-07','t2',2,'b','B 01',52.1,21.2,'2026-12-07 11:10+00','2026-12-07 11:11+00',100,false),
                 ('2026-12-07','t2',3,'c','C 01',52.2,21.4,'2026-12-07 11:20+00','2026-12-07 11:20+00',200,false)""");
        jdbc.execute("""
                INSERT INTO timetable_shapes (shape_id, points) VALUES ('curved',
                 '[[52.0,21.0,0],[52.1,21.2,100],[52.2,21.2,150],[52.2,21.4,200]]')""");
        // two forecasts for stop B of t1: the one issued 15 min before the bus came (11:14) is the one shown
        jdbc.execute("""
                INSERT INTO forecasts (issued_at, service_date, trip_id, seq, model_version, predicted, p10, p90)
                VALUES ('2026-12-06 10:59+00','2026-12-06','t1',2,'m','2026-12-06 11:12+00','2026-12-06 11:11+00','2026-12-06 11:13+00'),
                       ('2026-12-06 11:05+00','2026-12-06','t1',2,'m','2026-12-06 11:15+00','2026-12-06 11:13+00','2026-12-06 11:17+00')""");
        history = new JdbcFleetHistory(jdbc);
    }

    @Test
    void recordedTakesEachVehiclesLastPositionAndTheDelayFromItsLastStop() {
        var buses = history.recordedAt(Instant.parse("2026-12-06T11:15:40Z"));
        assertThat(buses).hasSize(2);   // 8888 was last heard of 75 minutes earlier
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
    void recordedIsEmptyBeforeTheFirstStoredPosition() {
        assertThat(history.recordedAt(Instant.parse("2026-12-06T11:13:00Z"))).isEmpty();
    }

    @Test
    void aTripShowsOnlyThePassagesMeasuredByThatMoment() {
        var early = history.tripAt("t1", Instant.parse("2026-12-06T11:05:00Z")).orElseThrow();   // stop A passed at 11:01
        assertThat(early.stops()).hasSize(3);
        assertThat(early.stops().get(0).delayMin()).isEqualTo(1.0);
        assertThat(early.stops().get(1).delayMin()).isNull();   // B was left at 11:14: not yet
        var later = history.tripAt("t1", Instant.parse("2026-12-06T11:30:00Z")).orElseThrow();
        assertThat(later.stops().get(1).delayMin()).isEqualTo(3.0);
        assertThat(later.stops().get(1).name()).isEqualTo("B 01");
        assertThat(history.tripAt("missing", Instant.parse("2026-12-06T11:30:00Z"))).isEmpty();
    }

    @Test
    void scheduledPlacesTheBusBetweenItsStopsByTime() {
        // 11:15 is halfway between leaving B (11:11) and reaching C (11:20)? 4 of 9 minutes
        var buses = history.scheduledAt(Instant.parse("2026-12-06T11:15:00Z"));
        assertThat(buses).hasSize(1);
        var bus = buses.getFirst();
        assertThat(bus.vehicle()).isNull();
        assertThat(bus.lastStop()).isEqualTo("B 01");
        assertThat(bus.lat()).isCloseTo(52.1 + 0.1 * 4 / 9, within(1e-6));
        assertThat(bus.lon()).isCloseTo(21.2 + 0.2 * 4 / 9, within(1e-6));
        assertThat(bus.bearing()).isEqualTo(51L);   // no shape stored: from B towards C
        assertThat(history.scheduledAt(Instant.parse("2026-12-06T10:59:00Z"))).isEmpty();   // not started
        assertThat(history.scheduledAt(Instant.parse("2026-12-06T11:21:00Z"))).isEmpty();   // finished
    }

    @Test
    void scheduledFollowsTheStoredShapeAndTripAtReturnsIt() {
        // 11:15 is 4 of 9 minutes after leaving B: 4/9 of the way along from 100 to 200 m = 144.4 m, on the leg going north
        var bus = history.scheduledAt(Instant.parse("2026-12-07T11:15:00Z")).getFirst();
        assertThat(bus.lat()).isCloseTo(52.1 + 0.1 * (144.444 - 100) / 50, within(1e-4));
        assertThat(bus.lon()).isCloseTo(21.2, within(1e-6));   // a straight line would be at 21.289
        var trip = history.tripAt("t2", Instant.parse("2026-12-07T11:30:00Z")).orElseThrow();
        assertThat(trip.shape()).hasSize(4);
        assertThat(history.tripAt("t1", Instant.parse("2026-12-06T11:30:00Z")).orElseThrow().shape()).isEmpty();
    }

    /** Playback asks for many moments at once: the batch must answer each exactly as a single question would. */
    @Test
    void manyMomentsAtOnceAnswerAsOneAtATime() {
        // 30 s apart across the recorded readings, the trip's stops and the second day's trip, crossing midnight
        List<Instant> moments = new java.util.ArrayList<>();
        for (Instant t = Instant.parse("2026-12-06T10:58:00Z"); t.isBefore(Instant.parse("2026-12-06T11:22:00Z")); t = t.plusSeconds(30)) {
            moments.add(t);
        }
        moments.add(Instant.parse("2026-12-06T22:59:30Z"));   // 23:59:30 in Warsaw
        moments.add(Instant.parse("2026-12-07T11:15:00Z"));
        var recorded = history.recordedAt(moments);
        var scheduled = history.scheduledAt(moments);
        assertThat(recorded).hasSize(moments.size());
        assertThat(scheduled).hasSize(moments.size());
        for (int i = 0; i < moments.size(); i++) {
            assertThat(recorded.get(i)).as("recorded at %s", moments.get(i)).isEqualTo(history.recordedAt(moments.get(i)));
            assertThat(scheduled.get(i)).as("scheduled at %s", moments.get(i)).isEqualTo(history.scheduledAt(moments.get(i)));
        }
        assertThat(recorded.stream().mapToInt(List::size).sum()).isPositive();
        assertThat(scheduled.stream().mapToInt(List::size).sum()).isPositive();
        assertThat(history.recordedAt(List.<Instant>of())).isEmpty();
        assertThat(history.scheduledAt(List.<Instant>of())).isEmpty();
    }

    @Test
    void aVehiclesDayListsItsPassagesInOrderWithTheForecastFrom15MinutesBefore() {
        var day = history.vehicleDay("1710", java.time.LocalDate.of(2026, 12, 6));
        assertThat(day).hasSize(2);
        assertThat(day.get(0).stopName()).isEqualTo("A 01");
        assertThat(day.get(0).headsign()).isEqualTo("Olesin");
        assertThat(day.get(0).p10()).isNull();
        var b = day.get(1);
        assertThat(b.delayMin()).isEqualTo(3.0);
        assertThat(b.p10()).isEqualTo(Instant.parse("2026-12-06T11:11:00Z"));   // issued 10:59 = 11:14 − 15 min
        assertThat(history.vehicleDay("1710", java.time.LocalDate.of(2026, 12, 7))).isEmpty();
        assertThat(history.vehicleDay("9999", java.time.LocalDate.of(2026, 12, 6))).isEmpty();
    }

    @Test
    void aLinesDayListsThePassagesOfAllItsVehicles() {
        var day = history.lineDay("134", java.time.LocalDate.of(2026, 12, 6));
        assertThat(day).hasSize(2).allSatisfy(p -> assertThat(p.vehicle()).isEqualTo("1710"));
        assertThat(day.get(0).passage().stopName()).isEqualTo("A 01");
        assertThat(day.get(1).passage().delayMin()).isEqualTo(3.0);
        assertThat(history.lineDay("135", java.time.LocalDate.of(2026, 12, 6))).isEmpty();
    }

    @Test
    void theRunsOfADayComeByLineWithTheirFirstAndLastPassage() {
        var runs = history.vehiclesOn(java.time.LocalDate.of(2026, 12, 6));
        assertThat(runs).containsExactly(new pl.kiedydojade.core.bus.port.FleetHistory.DayRun("134", "004", "1710",
                Instant.parse("2026-12-06T11:01:00Z"), Instant.parse("2026-12-06T11:14:00Z")));
    }
}
