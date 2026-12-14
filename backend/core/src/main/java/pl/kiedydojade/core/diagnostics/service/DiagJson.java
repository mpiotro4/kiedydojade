package pl.kiedydojade.core.diagnostics.service;

import java.util.List;
import pl.kiedydojade.domain.bus.Poll;
import pl.kiedydojade.domain.timetable.Timetable;

/** The JSON of the diagnostics page (snake_case names). Times are ISO instants; {@code *_age_s} are seconds up to now. */
public final class DiagJson {
    private DiagJson() {}

    public record Jvm(long usedMb, long maxMb, int threads) {}

    public record Config(List<String> lines, long pollIntervalS, List<String> collectionHours, int matcherVersion,
                         int timetableDaysAhead) {}

    public record PollRow(String at, boolean ok, int fetched, int stored, int duplicates, int stale, int gpsJumps,
                          int matched, int unmatched, int rtVehicles, long ms, String error) {}

    public record Poll(String lastPoll, Long lastPollAgeS, String lastSuccess, Long lastSuccessAgeS, int consecutiveFailures,
                       String lastError, long expectedIntervalS, List<PollRow> recent) {}

    /**
     * One vehicle the API has returned since the app started. {@code presence}: "online" (in the latest poll, GPS fresh),
     * "stale_gps" (in the latest poll but its GPS time is old), "missing" (not in the latest poll).
     */
    public record Vehicle(String vehicle, String line, String brigade, String presence, String gpsTime, long gpsAgeS,
                          String seenAt, long seenAgeS, String matchStatus, String reason, String headsign,
                          Double delayMin, Boolean rtAgrees, double lat, double lon) {}

    /** A trip that should be running now (by the timetable) whose brigade has no vehicle in the latest poll. */
    public record Silent(String line, String brigade, String tripId, String headsign, String from, String to,
                         String lastVehicle, String lastSeen, Long lastSeenAgeS) {}

    /** {@code serviceDates}: the service days that have trips in memory; {@code hasToday} false means a stale or wrong timetable. */
    public record Timetable(String day, int trips, String loadedAt, List<String> serviceDates, boolean hasToday) {}

    public record Table(String name, long rows, long totalBytes, long dataBytes) {}

    public record DayCount(String day, long positions) {}

    /** {@code growthBytesPerDay}: the positions table's size over the days it spans (null with under a day of data). */
    public record Storage(long databaseBytes, List<Table> tables, String oldestPosition, String newestPosition,
                          Double spanDays, Long growthBytesPerDay, List<DayCount> positionsPerDay) {}

    public record Db(String lastFetchedAt, Long lastFetchedAgeS, long positionsLastHour, long vehiclesLastTenMin,
                     long passagesToday, List<String> timetableDays, Storage storage) {}

    public record Diag(String now, String startedAt, long uptimeS, Jvm jvm, Config config, Poll poll,
                       List<Vehicle> vehicles, List<Silent> silent, Timetable timetable, Db db, String dbError) {}

    public record LogLine(String at, String level, String logger, String message) {}
}
