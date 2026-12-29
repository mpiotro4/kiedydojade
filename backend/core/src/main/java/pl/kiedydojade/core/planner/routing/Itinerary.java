package pl.kiedydojade.core.planner.routing;

import java.util.List;

/** One way from a place to another: walks and rides in turn. Stops, patterns and trips are the network's indexes. */
public record Itinerary(List<Part> parts) {
    public sealed interface Part permits Walk, Ride {}

    public record Walk(int from, int to, int seconds) implements Part {}

    /** Gets on at the pattern's call {@code board} and off at {@code alight}. */
    public record Ride(int pattern, int trip, int board, int alight) implements Part {}

    public List<Ride> rides() {
        return parts.stream().filter(Ride.class::isInstance).map(Ride.class::cast).toList();
    }

    public int walkSeconds() {
        return parts.stream().mapToInt(p -> p instanceof Walk w ? w.seconds() : 0).sum();
    }

    /** The walk to the first ride (0 without one). */
    int walkBefore() {
        return parts.getFirst() instanceof Walk w ? w.seconds() : 0;
    }

    int walkAfter() {
        return parts.getLast() instanceof Walk w ? w.seconds() : 0;
    }

    /** When to set off to make the first ride, as expected. */
    public int start(LiveTimes live) {
        Ride first = rides().getFirst();
        return live.departure(first.pattern(), first.trip(), first.board()) - walkBefore();
    }

    public int end(LiveTimes live) {
        Ride last = rides().getLast();
        return live.arrival(last.pattern(), last.trip(), last.alight()) + walkAfter();
    }
}
