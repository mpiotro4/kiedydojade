package pl.kiedydojade.core.planner.network;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import pl.kiedydojade.core.planner.network.TransitNetwork.Call;
import pl.kiedydojade.core.planner.network.TransitNetwork.Pattern;
import pl.kiedydojade.core.planner.network.TransitNetwork.Place;
import pl.kiedydojade.core.planner.network.TransitNetwork.Stop;
import pl.kiedydojade.core.planner.network.TransitNetwork.Trip;
import pl.kiedydojade.core.planner.network.TransitNetwork.Walk;
import pl.kiedydojade.domain.enums.TransportMode;
import pl.kiedydojade.domain.geo.Geo;

/** Collects stops and trips and packs them into a {@link TransitNetwork}. Not thread-safe; used once. */
public final class NetworkBuilder {
    /** Walking pace, and how much longer than a straight line a walk is. */
    private static final double WALK_M_PER_S = 1.2;
    private static final double DETOUR = 1.3;
    /** Stairs and escalators between the street and a metro platform, or between two platforms. */
    static final int METRO_ACCESS_S = 90;
    /** Changing between different places: only this near in a straight line, as there may be tracks or a fence between. */
    private static final double WALK_BETWEEN_M = 300;
    private static final double WALK_WITHIN_M = 800;
    /** Poles whose ids share the first four digits belong together, unless they are this far apart (the feed has such pairs). */
    private static final double SAME_PLACE_M = 700;
    private static final int GROUP_DIGITS = 4;

    private record RawStop(String id, String name, String code, String town, double lat, double lon) {}

    /** The calls of a trip: per stop its index, the feed's sequence, times (seconds after the trip's start) and flags. */
    public record Calls(String[] stopIds, int[] seqs, int[] arr, int[] dep, boolean[] boards, boolean[] onRequest) {}

    private record PatternKey(String line, TransportMode mode, List<String> stops, IntArray seqs, String flags) {}

    private record IntArray(int[] v) {
        @Override
        public boolean equals(Object o) {
            return o instanceof IntArray a && Arrays.equals(v, a.v);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(v);
        }

        @Override
        public String toString() {
            return Arrays.toString(v);
        }
    }

    private static final class Group {
        final PatternKey key;
        final Calls calls;
        final List<Trip> trips = new ArrayList<>();

        Group(PatternKey key, Calls calls) {
            this.key = key;
            this.calls = calls;
        }
    }

    private final Instant base;
    private final LocalDate firstDay;
    private final LocalDate lastDay;
    private final Map<String, RawStop> rawStops = new HashMap<>();
    private final Map<PatternKey, Group> groups = new LinkedHashMap<>();
    private final Map<IntArray, int[]> profiles = new HashMap<>();
    private final Map<String, float[]> shapes = new HashMap<>();

    /** {@code base}: the moment the network's seconds count from, not after the first trip. */
    public NetworkBuilder(Instant base, LocalDate firstDay, LocalDate lastDay) {
        this.base = base;
        this.firstDay = firstDay;
        this.lastDay = lastDay;
    }

    public void addStop(String id, String name, String code, String town, double lat, double lon) {
        rawStops.put(id, new RawStop(id, name, code, town, lat, lon));
    }

    /**
     * A trip starting at {@code start} ({@code headwayS}: one of the metro's trains, that many seconds apart, else 0);
     * its calls' times are seconds after that. A trip at a stop that was not added is left out.
     */
    public void addTrip(String tripId, LocalDate day, String line, TransportMode mode, String directionId, String headsign,
                        String shapeId, int headwayS, Calls calls, Instant start) {
        if (calls.stopIds().length < 2 || !Arrays.stream(calls.stopIds()).allMatch(rawStops::containsKey)) {
            return;
        }
        var key = new PatternKey(line, mode, Arrays.asList(calls.stopIds()), new IntArray(calls.seqs()),
                Arrays.toString(calls.boards()));
        Group g = groups.computeIfAbsent(key, k -> new Group(k, calls));
        int[] arr = profile(calls.arr());
        int[] dep = Arrays.equals(calls.arr(), calls.dep()) ? arr : profile(calls.dep());
        g.trips.add(new Trip(tripId, day, directionId, headsign, shapeId,
                (int) (start.getEpochSecond() - base.getEpochSecond()), arr, dep, headwayS));
    }

    private int[] profile(int[] times) {
        return profiles.computeIfAbsent(new IntArray(times), IntArray::v);
    }

    /** {@code points}: lat, lon, lat, lon... */
    public void addShape(String shapeId, float[] points) {
        shapes.put(shapeId, points);
    }

    public TransitNetwork build() {
        Map<String, Set<Group>> serving = new TreeMap<>();              // only stops some trip calls at
        for (Group g : groups.values()) {
            for (int i = 0; i < g.calls.stopIds().length; i++) {
                var at = serving.computeIfAbsent(g.calls.stopIds()[i], k -> new LinkedHashSet<>());
                if (g.calls.boards()[i]) {
                    at.add(g);
                }
            }
        }
        List<Stop> stops = new ArrayList<>();
        List<Place> places = new ArrayList<>();
        Map<String, Integer> index = new HashMap<>();
        for (List<RawStop> members : placesOf(serving)) {
            addPlace(members, serving, stops, places, index);
        }
        Map<String, Integer> placeById = new HashMap<>();
        for (int i = 0; i < places.size(); i++) {
            placeById.put(places.get(i).id(), i);
        }

        List<Pattern> patterns = new ArrayList<>();
        for (Group g : groups.values()) {
            int[] at = Arrays.stream(g.calls.stopIds()).mapToInt(index::get).toArray();
            for (List<Trip> trips : withoutOvertaking(g.trips)) {
                patterns.add(new Pattern(g.key.line(), g.key.mode(), at, g.calls.seqs(), g.calls.boards(),
                        g.calls.onRequest(), trips.toArray(Trip[]::new)));
            }
        }
        List<List<Call>> calls = new ArrayList<>();
        stops.forEach(s -> calls.add(new ArrayList<>()));
        for (int p = 0; p < patterns.size(); p++) {
            int[] at = patterns.get(p).stops();
            for (int i = 0; i < at.length; i++) {
                if (patterns.get(p).boards()[i]) {
                    calls.get(at[i]).add(new Call(p, i));
                }
            }
        }
        return new TransitNetwork(base, firstDay, lastDay, List.copyOf(stops), List.copyOf(places), placeById,
                List.copyOf(patterns), walks(stops), calls.stream().map(c -> c.toArray(Call[]::new)).toArray(Call[][]::new),
                shapes);
    }

    // ---------------------------------------------------------------- places

    private static boolean isMetro(Set<Group> serving) {
        return serving.stream().anyMatch(g -> g.key.mode() == TransportMode.METRO);
    }

    /** The served stops by place: same first digits of the id, and near each other. */
    private List<List<RawStop>> placesOf(Map<String, Set<Group>> serving) {
        Map<String, List<List<RawStop>>> byDigits = new TreeMap<>();
        for (var e : serving.entrySet()) {
            if (e.getValue().isEmpty()) {
                continue;                                               // only passed through
            }
            RawStop s = rawStops.get(e.getKey());
            var near = byDigits.computeIfAbsent(digits(s.id()), k -> new ArrayList<>());
            List<RawStop> home = near.stream().filter(c -> c.stream().anyMatch(o ->
                    Geo.distanceM(o.lat(), o.lon(), s.lat(), s.lon()) <= SAME_PLACE_M)).findFirst().orElse(null);
            if (home == null) {
                home = new ArrayList<>();
                near.add(home);
            }
            home.add(s);
        }
        List<List<RawStop>> out = new ArrayList<>();
        byDigits.values().forEach(out::addAll);
        // the poles trips only pass through still need an index, but nobody picks them
        serving.forEach((id, by) -> {
            if (by.isEmpty()) {
                out.add(List.of(rawStops.get(id)));
            }
        });
        return out;
    }

    private static String digits(String stopId) {
        return stopId.length() <= GROUP_DIGITS ? stopId : stopId.substring(0, GROUP_DIGITS);
    }

    private void addPlace(List<RawStop> members, Map<String, Set<Group>> serving, List<Stop> stops, List<Place> places,
                          Map<String, Integer> index) {
        boolean served = !serving.get(members.getFirst().id()).isEmpty();
        int place = served ? places.size() : -1;
        int[] own = new int[members.size()];
        Map<String, Integer> names = new LinkedHashMap<>();
        Set<TransportMode> modes = EnumSet.noneOf(TransportMode.class);
        Set<String> lines = new TreeSet<>(LINES);
        double lat = 0;
        double lon = 0;
        String town = "";
        for (int i = 0; i < own.length; i++) {
            RawStop s = members.get(i);
            Set<Group> by = serving.get(s.id());
            boolean metro = isMetro(by);
            own[i] = stops.size();
            index.put(s.id(), own[i]);
            stops.add(new Stop(s.id(), s.name(), s.code(), s.lat(), s.lon(), metro, place));
            names.merge(s.name(), metro ? 0 : 1, Integer::sum);        // the name on the street signs wins
            by.forEach(g -> {
                modes.add(g.key.mode());
                lines.add(g.key.line());
            });
            lat += s.lat() / own.length;
            lon += s.lon() / own.length;
            town = town.isEmpty() ? s.town() : town;
        }
        if (!served) {
            return;
        }
        String name = names.entrySet().stream().max(Comparator.comparingInt(Map.Entry::getValue)).orElseThrow().getKey();
        String digits = digits(members.getFirst().id());
        boolean taken = places.stream().anyMatch(p -> p.id().equals(digits));
        places.add(new Place(taken ? members.getFirst().id() : digits, name, town,
                names.keySet().stream().filter(n -> !n.equals(name)).toList(), lat, lon, own, modes,
                List.copyOf(lines)));
    }

    /** Metro first, then the numbers by value, then the lines with a letter. */
    static final Comparator<String> LINES = Comparator.<String>comparingInt(l -> l.matches("M[0-9]") ? 0
            : l.matches("[0-9]+") ? 1 : 2).thenComparingInt(String::length).thenComparing(Comparator.naturalOrder());

    // ---------------------------------------------------------------- patterns

    /** The trips by start, split so that in each list a later trip is never ahead of an earlier one at any stop. */
    private static List<List<Trip>> withoutOvertaking(List<Trip> trips) {
        trips.sort(Comparator.comparingInt(Trip::start));
        List<List<Trip>> out = new ArrayList<>();
        for (Trip t : trips) {
            List<Trip> home = out.stream().filter(l -> follows(l.getLast(), t)).findFirst().orElse(null);
            if (home == null) {
                home = new ArrayList<>();
                out.add(home);
            }
            home.add(t);
        }
        return out;
    }

    private static boolean follows(Trip before, Trip after) {
        if (before.arr() == after.arr() && before.dep() == after.dep()) {
            return true;                                                // the same running times, a later start
        }
        for (int i = 0; i < after.arr().length; i++) {
            if (after.arrival(i) < before.arrival(i) || after.departure(i) < before.departure(i)) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- on foot

    private static Walk[][] walks(List<Stop> stops) {
        double cell = WALK_WITHIN_M;
        Map<Long, List<Integer>> grid = new HashMap<>();
        double[][] xy = new double[stops.size()][];
        for (int i = 0; i < xy.length; i++) {
            xy[i] = Geo.toXy(stops.get(i).lat(), stops.get(i).lon());
            grid.computeIfAbsent(cell(xy[i][0] / cell, xy[i][1] / cell), k -> new ArrayList<>()).add(i);
        }
        Walk[][] out = new Walk[xy.length][];
        for (int i = 0; i < xy.length; i++) {
            Stop a = stops.get(i);
            List<Walk> from = new ArrayList<>();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int j : grid.getOrDefault(cell(xy[i][0] / cell + dx, xy[i][1] / cell + dy), List.of())) {
                        Stop b = stops.get(j);
                        double d = Math.hypot(xy[i][0] - xy[j][0], xy[i][1] - xy[j][1]);
                        boolean samePlace = a.place() == b.place();
                        if (i != j && a.place() >= 0 && b.place() >= 0 && d <= (samePlace ? WALK_WITHIN_M : WALK_BETWEEN_M)) {
                            from.add(new Walk(j, (int) Math.round(d * DETOUR / WALK_M_PER_S)
                                    + (a.metro() || b.metro() ? METRO_ACCESS_S : 0)));
                        }
                    }
                }
            }
            out[i] = from.toArray(Walk[]::new);
        }
        return out;
    }

    private static long cell(double x, double y) {
        return ((long) Math.floor(x) << 32) ^ ((long) Math.floor(y) & 0xffffffffL);
    }
}
