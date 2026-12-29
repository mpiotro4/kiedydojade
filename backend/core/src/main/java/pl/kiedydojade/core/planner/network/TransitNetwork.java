package pl.kiedydojade.core.planner.network;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import pl.kiedydojade.domain.enums.TransportMode;

/**
 * The timetable of several consecutive service days, packed for searching connections: trips with the same stops are
 * grouped into patterns, and times are whole seconds counted from {@link #base()} (so a search runs over midnight
 * without noticing). Built once per feed by {@link NetworkBuilder}, then only read, by any number of threads.
 */
public final class TransitNetwork {
    /** A pole, a tram platform or a metro platform. {@code name} has no pole code; {@code place}: an index of {@link #places()}. */
    public record Stop(String id, String name, String code, double lat, double lon, boolean metro, int place) {}

    /**
     * What a rider calls a stop: all the poles of one junction together with the metro station there. {@code aliases}:
     * other names in use ("Świętokrzyska" for "Metro Świętokrzyska"). {@code stops}: indexes of {@link #stops()}.
     */
    public record Place(String id, String name, String town, List<String> aliases, double lat, double lon, int[] stops,
                        Set<TransportMode> modes, List<String> lines) {}

    /**
     * One trip on one service day. {@code arr} and {@code dep}: seconds after {@code start}, shared between trips that
     * run alike. {@code headwayS}: for the metro, which has no timetable but a train every so many seconds; else 0.
     */
    public record Trip(String id, LocalDate day, String directionId, String headsign, String shapeId, int start,
                       int[] arr, int[] dep, int headwayS) {
        public int arrival(int i) {
            return start + arr[i];
        }

        public int departure(int i) {
            return start + dep[i];
        }
    }

    /**
     * Trips of a line calling at the same stops, by departure; none overtakes another by the timetable. {@code boards}:
     * whether passengers get on and off there. {@code seqs}: the feed's stop_sequence of each call.
     */
    public record Pattern(String line, TransportMode mode, int[] stops, int[] seqs, boolean[] boards, boolean[] onRequest,
                          Trip[] trips) {}

    /** A place on foot from a stop: which stop and how many seconds. */
    public record Walk(int to, int seconds) {}

    /** Where a pattern calls at a stop. */
    public record Call(int pattern, int position) {}

    private final Instant base;
    private final LocalDate firstDay;
    private final LocalDate lastDay;
    private final List<Stop> stops;
    private final List<Place> places;
    private final Map<String, Integer> placeById;
    private final List<Pattern> patterns;
    private final Walk[][] walks;
    private final Call[][] calls;
    private final Map<String, float[]> shapes;

    TransitNetwork(Instant base, LocalDate firstDay, LocalDate lastDay, List<Stop> stops, List<Place> places,
                   Map<String, Integer> placeById, List<Pattern> patterns, Walk[][] walks, Call[][] calls,
                   Map<String, float[]> shapes) {
        this.base = base;
        this.firstDay = firstDay;
        this.lastDay = lastDay;
        this.stops = stops;
        this.places = places;
        this.placeById = placeById;
        this.patterns = patterns;
        this.walks = walks;
        this.calls = calls;
        this.shapes = shapes;
    }

    public Instant base() {
        return base;
    }

    public LocalDate firstDay() {
        return firstDay;
    }

    public LocalDate lastDay() {
        return lastDay;
    }

    public List<Stop> stops() {
        return stops;
    }

    public List<Place> places() {
        return places;
    }

    /** The place with this id; null when there is none. */
    public Place place(String id) {
        Integer i = placeById.get(id);
        return i == null ? null : places.get(i);
    }

    public List<Pattern> patterns() {
        return patterns;
    }

    /** The other stops within a short walk of the stop. */
    public Walk[] walksFrom(int stop) {
        return walks[stop];
    }

    public Call[] callsAt(int stop) {
        return calls[stop];
    }

    /** The route's points as lat, lon, lat, lon...; null when the feed has none. */
    public float[] shape(String shapeId) {
        return shapes.get(shapeId);
    }

    public int tripCount() {
        return patterns.stream().mapToInt(p -> p.trips().length).sum();
    }

    public int seconds(Instant t) {
        return (int) (t.getEpochSecond() - base.getEpochSecond());
    }

    public Instant instant(int seconds) {
        return base.plusSeconds(seconds);
    }
}
