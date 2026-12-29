package pl.kiedydojade.core.planner.service;

import java.util.List;

/**
 * The JSON of the trip planner page (snake_case names). Times are local HH:mm strings; {@code *At}: epoch seconds, for
 * counting down.
 */
public final class PlanJson {
    private PlanJson() {}

    /**
     * A stop to choose: every pole of the junction and the metro station there. {@code town} is null in Warsaw,
     * {@code aka}: other names it is known by. {@code modes}: "metro", "tram", "bus".
     */
    public record Place(String id, String name, String town, List<String> aka, double lat, double lon, List<String> modes,
                        List<String> lines) {}

    /** {@code lastDay}: the last day (yyyy-MM-dd) connections can be searched for. */
    public record Places(String lastDay, List<Place> places) {}

    /** {@code code}: the pole's number, or the metro platform's. */
    public record Point(String name, String code, double lat, double lon) {}

    /** A stop on the way; {@code code} as in {@link Point}. */
    public record PathStop(String name, String code, double lat, double lon, String scheduled, String expected) {}

    /** Where the leg's vehicle is now and how late it was at the last stop it was measured at. */
    public record Vehicle(double lat, double lon, long ageS, String lastStop, Double delayMin) {}

    /**
     * A walk ({@code type} "walk": only the points and the times matter) or a ride ("ride"). {@code *Scheduled}: the
     * timetable's time; {@code *Expected}: the forecast's, or the same as scheduled without one. {@code source}:
     * "live" (forecast from the vehicle's own position), "forecast" (typical and current running times; it has not set
     * off), "schedule" (timetable only), "unseen" (it should be on its way but sends no position), "unmeasured" (its
     * position is known, but no stop has been measured yet, so its delay is not), "frequency" (the metro, about every {@code headwayS} seconds). {@code tight}: the change to this ride may fail. {@code waitMin}: the wait
     * before it, after a change. {@code stopId} and {@code directionId} name the ride for {@code /api/plan/usual}.
     */
    public record Leg(String type, String mode, String line, String headsign, Point from, Point to, long departureAt,
                      String departureScheduled, String departureExpected, Double departureDelayMin, long arrivalAt,
                      String arrivalScheduled, String arrivalExpected, Double arrivalDelayMin, int durationMin,
                      Integer waitMin, boolean tight, String source, Integer headwayS, Vehicle vehicle, String directionId,
                      String stopId, Long arrivalScheduledAt, List<PathStop> stops, List<double[]> path) {}

    /** The whole way by the timetable alone: the same lines, each change to the next one due. */
    public record Scheduled(String departure, String arrival, int durationMin) {}

    /**
     * One connection. The times are the expected ones; {@code scheduled}: the same way by the timetable.
     * {@code arrivalP10}/{@code arrivalP90}: the range that should hold 8 in 10 arrivals, null without a forecast.
     * {@code forecast}: whether any ride's times come from a forecast.
     */
    public record Journey(String id, long departureAt, String departure, long arrivalAt, String arrival, int durationMin,
                          Scheduled scheduled, int laterMin, String arrivalP10, String arrivalP90, boolean forecast,
                          int changes, int walkMin, boolean tight, List<Leg> legs) {}

    /**
     * {@code at}: the moment asked about (local, yyyy-MM-ddTHH:mm); {@code live}: it is now. {@code forecast}: whether
     * the traffic was taken into account (only for the near future); {@code positions}: whether vehicles' positions are
     * coming in now.
     */
    public record Plan(String at, long atEpoch, boolean live, boolean forecast, boolean positions, Point from, Point to,
                       List<Journey> journeys) {}

    /** The delay at a stop of the same run on earlier days, minutes: over {@code n} days the median and the extremes. */
    public record Usual(int n, Double median, Double min, Double max) {}
}
