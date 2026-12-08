package pl.kiedydojade.domain.model;

import java.time.Instant;
import java.util.List;

/** What the timetable page reads: the stops of a line's directions, and the passes of one stop through a day. */
public final class ScheduleView {
    private ScheduleView() {}

    public record Stop(String stopId, String name) {}

    /** One direction of a line on a day: the usual headsign and its stops in route order. */
    public record Direction(String id, String headsign, List<Stop> stops) {}

    /**
     * One trip passing one stop. {@code scheduled} is the departure from the stop (arrival at the last one); {@code arrives} and {@code departs}
     * are both times of the stop, {@code first} and {@code last} tell the terminus (no arrival at the first, no departure at the last);
     * {@code actual}, {@code delayMin} and {@code method} are null where nothing was measured.
     */
    public record Arrival(String tripId, String brigade, String headsign, String variant, int seq, Instant scheduled,
                          Instant arrives, Instant departs, boolean first, boolean last,
                          Instant actual, Double delayMin, String method) {}
}
