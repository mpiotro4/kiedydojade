package pl.kiedydojade.core.planner.routing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.core.planner.network.NetworkBuilder;
import pl.kiedydojade.core.planner.network.TransitNetwork;
import pl.kiedydojade.domain.enums.TransportMode;

/**
 * A made-up network, times in minutes after {@link #T0}. Bus 1 goes A, B, C every 20 minutes and takes 10 min a stop; at
 * B, across the street, tram 2 leaves for D 3 and 23 minutes after bus 1 comes; bus 3 goes A to D directly but slowly.
 */
class RaptorTest {
    private static final Instant T0 = Instant.parse("2026-12-07T08:00:00Z");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 7);

    private final TransitNetwork net = network();
    private final LiveTimes live = new LiveTimes(net, T0);

    private static NetworkBuilder.Calls calls(String stops, int... minutes) {
        String[] ids = stops.split(" ");
        int[] s = IntStream.of(minutes).map(m -> m * 60).toArray();
        boolean[] boards = new boolean[ids.length];
        java.util.Arrays.fill(boards, true);
        return new NetworkBuilder.Calls(ids, IntStream.range(0, ids.length).toArray(), s, s, boards, new boolean[ids.length]);
    }

    private static TransitNetwork network() {
        var b = new NetworkBuilder(T0, DAY, DAY);
        b.addStop("100101", "Aleja", "01", "Warszawa", 52.20, 21.00);
        b.addStop("200101", "Brzeska", "01", "Warszawa", 52.23, 21.00);
        b.addStop("200102", "Brzeska", "02", "Warszawa", 52.2304, 21.00);         // 44 m from the other pole
        b.addStop("300101", "Celna", "01", "Warszawa", 52.26, 21.00);
        b.addStop("400101", "Dobra", "01", "Warszawa", 52.23, 21.05);
        b.addStop("400199", "Dobra", "99", "Warszawa", 52.33, 21.05);             // the same digits, 11 km away
        b.addStop("5001M:P1", "Eska", "A1", "", 52.26, 21.0005);
        b.addStop("5002M:P1", "Fala", "A2", "", 52.30, 21.0005);
        for (int i = 0; i < 3; i++) {
            b.addTrip("1-" + i, DAY, "1", TransportMode.BUS, "0", "Celna", "", 0, calls("100101 200101 300101", 0, 10, 20),
                    at(5 + 20 * i));
            b.addTrip("2-" + i, DAY, "2", TransportMode.TRAM, "0", "Dobra", "", 0, calls("200102 400101", 0, 8),
                    at(18 + 20 * i));
        }
        b.addTrip("3-0", DAY, "3", TransportMode.BUS, "0", "Dobra", "", 0, calls("100101 400101", 0, 60), at(6));
        b.addTrip("4-0", DAY, "4", TransportMode.BUS, "0", "Dobra", "", 0, calls("400101 400199", 0, 30), at(0));
        for (int i = 0; i < 20; i++) {
            b.addTrip("M", DAY, "M1", TransportMode.METRO, "0", "Fala", "", 180, calls("5001M:P1 5002M:P1", 0, 5), at(3 * i));
        }
        return b.build();
    }

    private static Instant at(int minutes) {
        return T0.plusSeconds(minutes * 60L);
    }

    private List<Itinerary> search(String from, String to, int minute) {
        return search(from, to, minute, Choice.ANY);
    }

    private List<Itinerary> search(String from, String to, int minute, Choice choice) {
        return new Raptor(net, live, choice).search(net.place(from).stops(), net.place(to).stops(), minute * 60);
    }

    private String lines(Itinerary it) {
        return String.join(" ", it.rides().stream().map(r -> net.patterns().get(r.pattern()).line()).toList());
    }

    /** The trip runs {@code late} minutes behind the timetable from its call {@code from} on. */
    private void delay(String tripId, int from, int late) {
        for (int p = 0; p < net.patterns().size(); p++) {
            var trips = net.patterns().get(p).trips();
            for (int t = 0; t < trips.length; t++) {
                if (trips[t].id().equals(tripId)) {
                    var trip = trips[t];
                    int[] e = IntStream.range(0, trip.arr().length).map(i -> trip.arrival(i) + (i < from ? 0 : late * 60)).toArray();
                    live.put(p, t, new LiveTimes.Expected(e, e, e, LiveTimes.Basis.POSITION));
                }
            }
        }
    }

    @Test
    void findsTheDirectWayAndTheFasterOneWithAChange() {
        var found = search("1001", "4001", 0);

        assertThat(found).extracting(this::lines).containsExactly("3", "1 2");
        assertThat(found).extracting(i -> i.end(live) / 60).containsExactly(66, 26);
        assertThat(found.getLast().parts().get(1)).isInstanceOfSatisfying(Itinerary.Walk.class, w ->
                assertThat(w.seconds()).isBetween(40, 60));                     // across the street
    }

    @Test
    void onlyTheChosenVehiclesAreUsed() {
        assertThat(search("1001", "4001", 0, new Choice(Set.of(TransportMode.BUS), 3, 60))).extracting(this::lines)
                .containsExactly("3");
        assertThat(search("1001", "4001", 0, new Choice(Set.of(TransportMode.METRO), 3, 60))).isEmpty();
    }

    @Test
    void noMoreChangesThanAskedFor() {
        assertThat(search("1001", "4001", 0, new Choice(Choice.ANY.modes(), 0, 60))).extracting(this::lines)
                .containsExactly("3");
    }

    @Test
    void moreTimeForTheChangeMeansTheNextTram() {
        // at Brzeska at 15, the trams leave at 18 and 38
        assertThat(search("1001", "4001", 0, new Choice(Choice.ANY.modes(), 3, 300)).getLast().end(live) / 60).isEqualTo(46);
    }

    @Test
    void aBusRunningLateMissesTheChange() {
        delay("1-0", 1, 4);                                                    // at Brzeska at 19, the tram left at 18

        assertThat(search("1001", "4001", 0).getLast().end(live) / 60).isEqualTo(46);
    }

    @Test
    void aBusThatShouldHaveLeftCanStillBeCaughtWhenItIsLate() {
        assertThat(search("1001", "3001", 10).getFirst().start(live) / 60).isEqualTo(25);
        delay("1-0", 0, 7);

        assertThat(search("1001", "3001", 10).getFirst().start(live) / 60).isEqualTo(12);
    }

    @Test
    void theMetroIsReachedOnFootWithTimeForTheStairs() {
        var it = search("1001", "5002", 0).getLast();

        assertThat(lines(it)).isEqualTo("1 M1");
        // off the bus at 25, some 35 m and 90 s of stairs and a minute in hand: the train at 30, not the one at 27
        assertThat(it.end(live) / 60).isEqualTo(35);
    }

    @Test
    void polesOfOneNumberFarApartAreTwoPlaces() {
        assertThat(net.places()).filteredOn(p -> p.name().equals("Dobra")).hasSize(2)
                .extracting(TransitNetwork.Place::id).containsExactly("4001", "400199");
    }

    @Test
    void nothingRunsAfterTheLastTrip() {
        assertThat(search("1001", "4001", 120)).isEmpty();
    }
}
