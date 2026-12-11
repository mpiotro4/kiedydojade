package pl.kiedydojade.domain.model;

/**
 * A reading as it was stored, with the trip it was matched to then ({@code null}: unmatched) and the trip
 * GTFS-RT gave the vehicle at that time ({@code null}: none), which is only used to check a new match.
 */
public record StoredPosition(Reading reading, String ourTripId, String rtTripId) {
    public StoredPosition(Reading reading, String ourTripId) {
        this(reading, ourTripId, null);
    }
}
