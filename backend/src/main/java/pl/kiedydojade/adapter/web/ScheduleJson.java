package pl.kiedydojade.adapter.web;

import java.util.List;

/** The JSON of the timetable page (snake_case names). Times are local display strings. */
public final class ScheduleJson {
    private ScheduleJson() {}

    public record StopOption(String stopId, String name) {}

    public record DirectionOption(String id, String headsign, List<StopOption> stops) {}

    /** What the page's selectors offer: the configured lines, and the chosen day's directions with their stops. */
    public record Options(List<String> lines, String line, String date, List<DirectionOption> directions) {}

    /**
     * One trip at the stop. {@code scheduled}: HH:mm (departure; arrival at the last stop), {@code arrives}/{@code departs}: HH:mm, null at
     * the first/last stop respectively, {@code dayOffset} 1 when the time is after midnight of the
     * service day. {@code actual}: HH:mm:ss, null where nothing was measured. {@code forecast}: null until a model
     * exists.
     */
    public record Row(String tripId, String brigade, String headsign, String variant, String scheduled, String arrives,
                      String departs, int dayOffset, long scheduledAt, String actual, Double delayMin, String method,
                      WebJson.ForecastJson forecast) {}

    /** How well the measurements cover the day, and how late the buses were. */
    public record Summary(int trips, int measured, Double meanDelayMin, Double maxDelayMin) {}

    /** {@code nextIndex}: the first row at or after the chosen moment (rows.size() if none). */
    public record Schedule(String at, String date, String weekday, String line, String directionId, String headsign,
                           String stopId, String stopName, int nextIndex, Summary summary, List<Row> rows) {}
}
