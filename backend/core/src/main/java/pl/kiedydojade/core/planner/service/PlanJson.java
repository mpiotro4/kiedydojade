package pl.kiedydojade.core.planner.service;

import java.util.List;

/** The JSON of the trip planner page (snake_case names). Times are local HH:mm strings. */
public final class PlanJson {
    private PlanJson() {}

    /** A stop as riders know it (no pole code), and the stops one can reach from it without changing. */
    public record StopName(String name, List<String> reachable) {}

    public record Stops(String line, String date, List<StopName> stops) {}

    /** Where the trip stops between boarding and getting off (both included), in order. */
    public record PathStop(String name, double lat, double lon, String scheduled) {}

    /** The last stop the bus was measured at: its delay there and how long ago that was. */
    public record LastSeen(String stop, Double delayMin, long agoS) {}

    /** The bus's last GPS position, {@code ageS} seconds old. */
    public record Bus(double lat, double lon, long ageS) {}

    /**
     * One bus from A to B. {@code *Expected}: the forecast where there is one, otherwise the timetable;
     * {@code *DelayMin} null when there is no forecast ({@code source} "schedule"), {@code source} "live" when
     * the expected times come from the bus's measured delay. {@code departureAt}/{@code arrivalAt}: the expected
     * times in epoch seconds, for counting down. {@code path}: the route from A to B as [lat, lon] points.
     */
    public record Ride(String tripId, String line, String brigade, String headsign, String fromStop, String toStop,
                       String departureScheduled, String departureExpected, long departureAt, Double departureDelayMin,
                       String arrivalScheduled, String arrivalExpected, long arrivalAt, Double arrivalDelayMin,
                       int durationMin, int stopCount, String source, String model, LastSeen lastSeen, Bus bus,
                       List<PathStop> stops, List<double[]> path) {}

    /** {@code at}: the moment asked about (local, yyyy-MM-ddTHH:mm); {@code live}: it is now. */
    public record Plan(String at, long atEpoch, boolean live, String line, String from, String to,
                       List<Ride> rides) {}
}
