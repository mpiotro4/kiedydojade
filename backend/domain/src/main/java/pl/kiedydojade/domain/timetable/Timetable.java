package pl.kiedydojade.domain.timetable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import pl.kiedydojade.domain.geo.Polyline;

/** The scheduled side: trips of a brigade, their stops and route shapes. */
public final class Timetable {
    private final Map<String, Trip> trips = new LinkedHashMap<>();
    private final Map<String, Polyline> shapes;
    private final Map<String, List<Trip>> byBrigade = new HashMap<>();

    public Timetable(List<Trip> tripList, Map<String, Polyline> shapes) {
        this.shapes = shapes;
        for (Trip t : tripList) {
            trips.put(t.tripId(), t);
        }
        List<Trip> sorted = new ArrayList<>(tripList);
        sorted.sort(Comparator.comparing(Trip::start));
        for (Trip t : sorted) {
            byBrigade.computeIfAbsent(t.line() + "\0" + brigadeKey(t.brigade()), k -> new ArrayList<>()).add(t);
        }
    }

    public Collection<Trip> trips() {
        return trips.values();
    }

    public Map<String, Polyline> shapes() {
        return shapes;
    }

    /** The brigade's trips ordered by start time. */
    public List<Trip> brigadeTrips(String line, String brigade) {
        return byBrigade.getOrDefault(line + "\0" + brigadeKey(brigade), List.of());
    }

    /** A brigade without leading zeros: the timetable writes "09" and "012", a position feed may write "9" and "12". */
    public static String brigadeKey(String brigade) {
        return brigade.replaceFirst("^0+(?=.)", "");
    }

    public Timetable merge(Timetable other) {
        List<Trip> all = new ArrayList<>(trips.values());
        all.addAll(other.trips.values());
        Map<String, Polyline> allShapes = new HashMap<>(shapes);
        allShapes.putAll(other.shapes);
        return new Timetable(all, allShapes);
    }
}
