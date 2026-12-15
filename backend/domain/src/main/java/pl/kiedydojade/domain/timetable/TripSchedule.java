package pl.kiedydojade.domain.timetable;

import java.time.Instant;
import java.util.List;

/**
 * One trip's stops as the timetable has them, with what was measured by a given moment. {@code actual},
 * {@code method} and {@code delayMin} of a stop are null until the bus passed it (as of that moment).
 */
public record TripSchedule(String tripId, String line, String headsign, String directionId, String brigade,
                           List<Stop> stops, List<double[]> shape) {
    /** Without a stored route shape: the route is then drawn straight between the stops. */
    public TripSchedule(String tripId, String line, String headsign, String directionId, String brigade,
                        List<Stop> stops) {
        this(tripId, line, headsign, directionId, brigade, stops, List.of());
    }

    /** {@code stopId}: the GTFS stop (pole) id, which names the road segments the forecast is built from. */
    public record Stop(int seq, String stopId, String name, boolean requestStop, double lat, double lon,
                       Instant scheduled, Instant actual, String method, Double delayMin) {}
}
