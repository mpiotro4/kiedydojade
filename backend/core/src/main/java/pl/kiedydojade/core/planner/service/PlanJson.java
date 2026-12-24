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
     * The delay at B (minutes, positive: late) as one model estimates it, and how far either side the actual delay
     * may be: half the model's p10-p90 range ({@code null} when the model gives none). {@code at}, {@code p10},
     * {@code p90}: the arrival and its range as local HH:mm, which is what the page writes.
     */
    public record Estimate(String model, double delayMin, Double plusMinusMin, String at, String p10, String p90) {}

    /**
     * One bus from A to B. {@code *Expected}: the app's forecast where there is one, otherwise the timetable;
     * {@code *DelayMin} null when there is no forecast. {@code source}: "live" when the tracker has real data on the
     * bus (on the map now, or measured at a stop in the last 20 min), "forecast" when there is only the model's
     * estimate (e.g. the trip has not started), "schedule" when there is neither. {@code estimates}: the delay at B
     * by each model the page compares, side by side. {@code departureAt}/{@code arrivalAt}: the expected
     * times in epoch seconds, for counting down. {@code path}: the route from A to B as [lat, lon] points.
     */
    public record Ride(String tripId, String line, String brigade, String headsign, String fromStop, String toStop,
                       String departureScheduled, String departureExpected, long departureAt, Double departureDelayMin,
                       String arrivalScheduled, String arrivalExpected, long arrivalAt, Double arrivalDelayMin,
                       int durationMin, int stopCount, String source, String model, List<Estimate> estimates,
                       LastSeen lastSeen, Bus bus,
                       List<PathStop> stops, List<double[]> path) {}

    /** {@code at}: the moment asked about (local, yyyy-MM-ddTHH:mm); {@code live}: it is now. */
    public record Plan(String at, long atEpoch, boolean live, String line, String from, String to,
                       List<Ride> rides) {}

    /**
     * What the same stop pair did on earlier days for this run (same brigade, same scheduled departure): the delay at B
     * over {@code n} days, as the median and the extremes.
     */
    public record Typical(int n, double median, double min, double max) {}

    /** The typical delay at B of one listed bus: what the same run (same departure time) did on earlier days. */
    public record RunTypical(String tripId, Typical typical) {}

    /** {@code typical}: one entry per asked trip that has history on earlier days. */
    public record TypicalDelays(String from, String to, List<RunTypical> runs) {}
}
