package pl.kiedydojade.core.timetable.service;

import java.util.List;
import pl.kiedydojade.core.bus.service.WebJson;

/** The JSON of the timetable page (snake_case names). Times are local display strings. */
public final class ScheduleJson {
    private ScheduleJson() {}

    public record StopOption(String stopId, String name) {}

    public record DirectionOption(String id, String headsign, List<StopOption> stops) {}

    /** What the page's selectors offer: the configured lines, and the chosen day's directions with their stops. */
    public record Options(List<String> lines, String line, String date, List<DirectionOption> directions) {}

    /**
     * One trip at the stop. {@code scheduled}: HH:mm, {@code dayOffset} 1 when the time is after midnight of the
     * service day. {@code actual}: HH:mm:ss, null where nothing was measured; {@code vehicle} likewise.
     * {@code forecast}: for a bus still expected the current one, for a measured pass the one kept from about 15
     * minutes before it came; null where there is none.
     * {@code enRouteMin}: the part of {@code delayMin} lost (negative: made up) on the road since the first stop measured
     * on the trip; {@code enRouteFrom} names that stop when it is not the trip's first. As in the trip panel.
     */
    public record Row(String tripId, String vehicle, String brigade, String headsign, String variant, String scheduled, int dayOffset,
                      long scheduledAt, String actual, Double delayMin, String method,
                      Double enRouteMin, String enRouteFrom,
                      WebJson.ForecastJson forecast) {}

    /** How well the measurements cover the day, and how late the buses were. */
    public record Summary(int trips, int measured, Double meanDelayMin, Double maxDelayMin) {}

    /** {@code nextIndex}: the first row at or after the chosen moment (rows.size() if none). */
    public record Schedule(String at, String date, String weekday, String line, String directionId, String headsign,
                           String stopId, String stopName, int nextIndex, Summary summary, List<Row> rows) {}
}
