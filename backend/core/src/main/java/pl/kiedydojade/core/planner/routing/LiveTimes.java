package pl.kiedydojade.core.planner.routing;

import java.time.Instant;
import pl.kiedydojade.core.planner.network.TransitNetwork;
import pl.kiedydojade.core.planner.network.TransitNetwork.Trip;

/**
 * When the trips are expected at their stops, as known at one moment ({@link #asOf()}), on top of the network's
 * timetable. Trips without an expectation run by the timetable. Shared by the requests of a few seconds and filled in as
 * they go: an expectation is only ever added, and one that a thread has not seen yet reads as "by the timetable".
 */
public final class LiveTimes {
    /** What an expectation rests on. */
    public enum Basis {
        /** The vehicle's own measured positions. */
        POSITION,
        /** Typical and current running times on the way; the vehicle has not set off yet. */
        MODEL
    }

    /** Per call of the trip, network seconds: the expected time with its 80% range. */
    public record Expected(int[] at, int[] p10, int[] p90, Basis basis) {}

    private final TransitNetwork network;
    private final Instant asOf;
    private final Expected[][] byPattern;
    private final int[] latest;                 // per pattern: the most seconds any of its trips runs late

    public LiveTimes(TransitNetwork network, Instant asOf) {
        this.network = network;
        this.asOf = asOf;
        this.byPattern = new Expected[network.patterns().size()][];
        this.latest = new int[byPattern.length];
    }

    public Instant asOf() {
        return asOf;
    }

    public synchronized void put(int pattern, int trip, Expected e) {
        Trip t = network.patterns().get(pattern).trips()[trip];
        for (int i = 0; i < e.at().length; i++) {
            latest[pattern] = Math.max(latest[pattern], e.at()[i] - t.departure(i));
        }
        if (byPattern[pattern] == null) {
            byPattern[pattern] = new Expected[network.patterns().get(pattern).trips().length];
        }
        byPattern[pattern][trip] = e;
    }

    /** Null when the trip is expected to run by the timetable. */
    public Expected get(int pattern, int trip) {
        Expected[] trips = byPattern[pattern];
        return trips == null ? null : trips[trip];
    }

    int latest(int pattern) {
        return latest[pattern];
    }

    public int departure(int pattern, int trip, int i) {
        Expected e = get(pattern, trip);
        return e == null ? network.patterns().get(pattern).trips()[trip].departure(i) : e.at()[i];
    }

    public int arrival(int pattern, int trip, int i) {
        Expected e = get(pattern, trip);
        return e == null ? network.patterns().get(pattern).trips()[trip].arrival(i) : e.at()[i];
    }
}
