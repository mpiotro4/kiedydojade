package pl.kiedydojade.domain.model;

/**
 * One non-duplicate reading after processing: what gets stored. {@code status} is null when the filter
 * rejected the reading. {@code matcherVersion} says which version of the matching logic produced it.
 */
public record Observation(java.time.Instant fetchedAt, Reading reading, FilterVerdict filter, Status status,
                          RtVehicle rt, int matcherVersion) {

    public String ourTripId() {
        return status != null && status.trip() != null ? status.trip().tripId() : null;
    }

    public String rtTripId() {
        return rt != null ? rt.tripId() : null;
    }
}
