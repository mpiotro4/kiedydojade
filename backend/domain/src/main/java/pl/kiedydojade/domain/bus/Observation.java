package pl.kiedydojade.domain.bus;

import pl.kiedydojade.domain.enums.FilterVerdict;

/**
 * One non-duplicate reading after processing: what gets stored. {@code status} is null when the filter
 * rejected the reading. {@code matcherVersion} says which version of the matching logic produced it.
 * {@code passages} are the stops this reading showed as newly passed (on the trip in {@code status}).
 */
public record Observation(java.time.Instant fetchedAt, Reading reading, FilterVerdict filter, Status status,
                          RtVehicle rt, int matcherVersion, java.util.List<Passage> passages) {

    public Observation(java.time.Instant fetchedAt, Reading reading, FilterVerdict filter, Status status,
                       RtVehicle rt, int matcherVersion) {
        this(fetchedAt, reading, filter, status, rt, matcherVersion, java.util.List.of());
    }

    public String ourTripId() {
        return status != null && status.trip() != null ? status.trip().tripId() : null;
    }

    public String rtTripId() {
        return rt != null ? rt.tripId() : null;
    }
}
