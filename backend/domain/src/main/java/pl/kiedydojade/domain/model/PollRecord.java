package pl.kiedydojade.domain.model;

import java.time.Instant;

/**
 * What one poll did, for the diagnostics page. {@code error} is null when the poll worked. Counts are of the
 * readings the API returned ({@code fetched}); {@code stored} excludes duplicates the database already has.
 */
public record PollRecord(Instant at, boolean ok, int fetched, int stored, int duplicates, int stale, int gpsJumps,
                         int matched, int unmatched, int rtVehicles, long ms, String error) {
    public static PollRecord failed(Instant at, String error) {
        return new PollRecord(at, false, 0, 0, 0, 0, 0, 0, 0, 0, 0, error);
    }
}
