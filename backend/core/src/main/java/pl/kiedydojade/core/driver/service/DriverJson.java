package pl.kiedydojade.core.driver.service;

import java.util.List;
import java.util.Map;

/**
 * The JSON of the driver app (snake_case names). Unlike the pages, the app computes with the times itself (also without
 * a connection), so they are epoch seconds. {@code android/core} has the same records in Kotlin: change both together.
 */
public final class DriverJson {
    private DriverJson() {}

    public record BrigadeOption(String brigade, long start, long end, int trips) {}

    /** What the app's selectors offer: the collected lines, and the chosen line's brigades on the day. */
    public record Brigades(List<String> lines, String line, String date, List<BrigadeOption> brigades) {}

    /** {@code alongM}: metres from the start of the trip's shape, the same scale as the shape's third value. */
    public record Stop(int seq, String stopId, String name, double lat, double lon, long arrival, long departure,
                       double alongM, boolean requestStop) {}

    public record Trip(String tripId, String headsign, String variant, String shapeId, List<Stop> stops) {}

    /** A brigade's whole service day; trips by start time. {@code shapes}: shape id → [[lat, lon, along_m], ...]. */
    public record Day(String line, String brigade, String date, List<Trip> trips, Map<String, List<double[]>> shapes) {}
}
