package pl.kiedydojade.domain.model;

/** A reading as it was stored, with the trip it was matched to then ({@code null}: unmatched). */
public record StoredPosition(Reading reading, String ourTripId) {}
