package pl.kiedydojade.domain.timetable;

import java.time.Instant;
import java.util.List;
import pl.kiedydojade.domain.forecast.Forecast;

/** What the timetable page reads: the stops of a line's directions, and the passes of one stop through a day. */
public final class ScheduleView {
    private ScheduleView() {}

    public record Stop(String stopId, String name) {}

    /** One direction of a line on a day: the usual headsign and its stops in route order. */
    public record Direction(String id, String headsign, List<Stop> stops) {}

    /**
     * One trip passing one stop. {@code scheduled} is the departure from the stop (arrival at the last one);
     * {@code actual}, {@code delayMin}, {@code method} and {@code vehicle} are null where nothing was measured.
     * {@code kept}: of the forecasts stored for a measured pass, the one issued closest to 15 minutes before the bus
     * came; null where none was stored.
     */
    public record Arrival(String tripId, String brigade, String headsign, String variant, int seq, Instant scheduled,
                          Instant actual, Double delayMin, String method, String vehicle, Forecast kept, Start start) {}

    /**
     * The first stop measured on the trip, when it is before this one. {@code whole}: it is the trip's first stop.
     */
    public record Start(String stopName, double delayMin, boolean whole) {}
}
