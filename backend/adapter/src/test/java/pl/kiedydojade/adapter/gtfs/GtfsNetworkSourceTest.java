package pl.kiedydojade.adapter.gtfs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.kiedydojade.core.planner.network.TransitNetwork;
import pl.kiedydojade.domain.enums.TransportMode;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.support.TestData;

class GtfsNetworkSourceTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 7);

    @TempDir
    Path dir;

    private void feed() throws IOException {
        file("routes.txt", "route_id,route_type", "M1,1", "S1,2", "9,0");
        file("calendar_dates.txt", "date,service_id,exception_type", "20261207,PcM,1", "20261208,PcM,1", "20261207,D7,1");
        file("trips.txt", "trip_id,route_id,service_id,shape_id,trip_headsign,direction_id", "M1:KAB,M1,PcM,s1,Kabaty,1",
                "rail,S1,D7,s1,Otwock,0", "tram,9,D7,s2,Gocławek,0");
        file("stops.txt", "stop_id,stop_name,stop_code,stop_lat,stop_lon,town_name",
                "7014M:P1,Świętokrzyska,A14,52.23584,21.00746,", "7013M:P1,Centrum,A13,52.23106,21.01019,",
                "701401,Metro Świętokrzyska,01,52.23635,21.00766,Warszawa", "701402,Metro Świętokrzyska,02,52.23416,21.00938,Warszawa",
                "701301,Centrum,01,52.22908,21.01191,Warszawa");
        file("frequencies.txt", "trip_id,start_time,end_time,headway_secs,exact_times", "M1:KAB,05:00:00,05:10:00,300,0",
                "M1:KAB,24:00:00,24:20:00,600,0");
        file("shapes.txt", "shape_id,shape_pt_sequence,shape_pt_lat,shape_pt_lon", "s1,0,52.23584,21.00746", "s1,1,52.23106,21.01019");
        file("stop_times.txt", "trip_id,stop_sequence,stop_id,arrival_time,departure_time,pickup_type,drop_off_type",
                "M1:KAB,0,7014M:P1,00:00:00,00:00:00,0,0", "M1:KAB,1,7013M:P1,00:02:00,00:02:00,0,0",
                "rail,0,701401,06:00:00,06:00:00,0,0", "rail,1,701301,06:10:00,06:10:00,0,0",
                "tram,0,701401,06:00:00,06:00:00,0,0", "tram,1,701402,06:01:00,06:02:00,1,1", "tram,2,701301,06:04:00,06:04:00,3,3");
    }

    private void file(String name, String... lines) throws IOException {
        Files.write(dir.resolve(name), java.util.List.of(lines));
    }

    private static TransitNetwork.Pattern pattern(TransitNetwork net, String line) {
        return net.patterns().stream().filter(p -> p.line().equals(line)).findFirst().orElseThrow();
    }

    @Test
    void theMetroRunsAtItsIntervalOnEveryDayAlsoPastMidnight() throws IOException {
        feed();
        var net = new GtfsNetworkSource(dir).load(DAY, 2);

        var metro = pattern(net, "M1");
        assertThat(metro.mode()).isEqualTo(TransportMode.METRO);
        assertThat(metro.trips()).extracting(t -> Times.local(net.instant(t.start())).toLocalDateTime().toString())
                .containsExactly("2026-12-07T05:00", "2026-12-07T05:05", "2026-12-08T00:00", "2026-12-08T00:10",
                        "2026-12-08T05:00", "2026-12-08T05:05", "2026-12-09T00:00", "2026-12-09T00:10");
        assertThat(metro.trips()).extracting(TransitNetwork.Trip::headwayS).startsWith(300, 300, 600);
        assertThat(net.shape("s1")).hasSize(4);
    }

    @Test
    void trainsAreLeftOutAndStopsWithoutPassengersAreOnlyPassed() throws IOException {
        feed();
        var net = new GtfsNetworkSource(dir).load(DAY, 2);

        assertThat(net.patterns()).extracting(TransitNetwork.Pattern::line).containsExactlyInAnyOrder("M1", "9");
        var tram = pattern(net, "9");
        assertThat(tram.boards()).containsExactly(true, false, true);
        assertThat(tram.onRequest()).containsExactly(false, false, true);
        assertThat(tram.trips()[0].departure(1) - tram.trips()[0].arrival(1)).isEqualTo(60);
    }

    @Test
    void theStationAndThePolesAboveItAreOnePlaceUnderTheNameOnTheStreet() throws IOException {
        feed();
        var net = new GtfsNetworkSource(dir).load(DAY, 2);

        var place = net.place("7014");
        assertThat(place.name()).isEqualTo("Metro Świętokrzyska");
        assertThat(place.aliases()).containsExactly("Świętokrzyska");
        assertThat(place.town()).isEqualTo("Warszawa");
        assertThat(place.modes()).containsExactly(TransportMode.METRO, TransportMode.TRAM);
        assertThat(place.lines()).containsExactly("M1", "9");
    }

    @Test
    void readsTheSameTripsAsTheTrackersTimetable() {
        var day = LocalDate.of(2026, 12, 6);
        var net = new GtfsNetworkSource(TestData.gtfs()).load(day, 1);
        var trips = new GtfsTimetableSource(TestData.gtfs(), java.util.List.of("134")).ofDay(day).trips();

        assertThat(net.tripCount()).isEqualTo(trips.size());
        for (var p : net.patterns()) {
            for (var t : p.trips()) {
                var same = trips.stream().filter(x -> x.tripId().equals(t.id())).findFirst().orElseThrow();
                assertThat(p.stops()).hasSize(same.stops().size());
                assertThat(net.instant(t.departure(3))).isEqualTo(same.stops().get(3).dep());
                assertThat(p.seqs()[3]).isEqualTo(same.stops().get(3).seq());
            }
        }
    }
}
