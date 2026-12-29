package pl.kiedydojade.core.bus.service;

import java.util.ArrayList;
import java.util.List;

/**
 * The exact JSON the pages read (snake_case names). These differ from the domain types: times are local display
 * strings, delays are rounded to 0.1 min, and the vehicle status is flattened. Points are [lat, lon].
 */
public final class WebJson {
    private WebJson() {}

    /**
     * {@code delayMin}: against the timetable at the last stop passed. {@code enRouteMin}: the part of it lost since
     * {@code enRouteFrom}, the first stop measured on this trip ({@code enRouteWhole}: the one it starts at).
     * {@code lostSince}: the time of the last position (HH:mm) of a bus that went silent on its way, else null.
     */
    public record MatchedVehicle(String line, String brigade, String vehicle, double lat, double lon, long ageS,
                                 String time, String rtTripId, String status, String note, String tripId,
                                 String direction, String variant, String tripStart, String lastStop,
                                 String lastStopScheduled, String lastStopActual, String lastStopMethod,
                                 Double delayMin, String delayNote, Double enRouteMin, String enRouteFrom,
                                 boolean enRouteWhole, Boolean rtAgrees, long distFromRouteM,
                                 String directionId, Long bearing, String lostSince) {}

    public record UnmatchedVehicle(String line, String brigade, String vehicle, double lat, double lon, long ageS,
                                   String time, String rtTripId, String reason) {}

    /** nextPollInS: seconds until the server's next poll of the city API (negative: overdue); null before the first one. */
    public record LiveSnapshot(String now, List<String> lines, List<MatchedVehicle> vehicles,
                               List<UnmatchedVehicle> unmatched, String lastPoll, boolean offline, Double nextPollInS) {
        public static LiveSnapshot empty(List<String> lines) {
            return new LiveSnapshot(null, lines, new ArrayList<>(), new ArrayList<>(), null, false, null);
        }
    }

    /** One bus at the chosen moment. vehicle, delay and last stop are null where the source has none. */
    public record AtBus(String line, String brigade, String vehicle, double lat, double lon, String time,
                        String tripId, String direction, String directionId, String status, Double delayMin,
                        String lastStop, String lastStopScheduled, String lastStopActual, Long bearing) {}

    /** mode: "recorded" (stored positions) or "schedule" (the timetable's plan); at: local time shown to the user. */
    public record AtSnapshot(String at, String mode, String note, List<AtBus> buses) {}

    /**
     * One moment of a playback: t = epoch seconds, mode as in AtSnapshot (decided per moment). A bus is an array, to
     * keep the answer small (see {@code Presenter.frameRow} for its order).
     */
    public record Frame(long t, String mode, List<List<Object>> buses) {}

    /** What stays the same about a bus from moment to moment; the fields of {@link AtBus}. */
    public record FrameTrip(String line, String brigade, String vehicle, String tripId, String direction,
                            String directionId) {}

    /**
     * Consecutive moments {@code stepS} seconds apart, for the page to animate between. The buses of the frames point
     * into {@code trips} and {@code stops} (stop names) by index, so each is sent once, not once per moment.
     */
    public record Frames(int stepS, String note, List<FrameTrip> trips, List<String> stops, List<Frame> frames) {}

    /** A predicted time for a stop (local display times); null in StopDetail while there is no model. */
    public record ForecastJson(String at, String p10, String p90, String model) {}

    /** A forecast made earlier for a stop, kept in {@code forecasts}: when it was made, and what it said. */
    public record IssuedJson(String issued, String at, String p10, String p90, String model) {}

    public record StopDetail(int seq, String name, boolean requestStop, double lat, double lon, String scheduled,
                             String actual, String method, Double delayMin, ForecastJson forecast,
                             List<IssuedJson> issued) {}

    /** A time without positions from the bus (HH:mm). */
    public record GapJson(String from, String to) {}

    /** {@code lostSince}, {@code gaps}: the bus is silent now, and was earlier on this trip; known for a live vehicle only. */
    public record VehicleDetail(String tripId, String line, String direction, String directionId, String brigade,
                                List<double[]> points, List<StopDetail> stops, String lostSince,
                                List<GapJson> gaps) {}

    /**
     * One stop of a vehicle's day: {@code t} minutes since the service day's midnight when it passed, the delay, and
     * the forecast made about 15 min before (lo/hi: its range, mid: the time itself; all as minutes after the timetable;
     * at/p10/p90: the same as local HH:mm).
     */
    public record DayStop(int seq, String name, String scheduled, String actual, double t, double delayMin, Double lo,
                          Double hi, Double mid, Boolean hit, String at, String p10, String p90) {}

    /** One trip the vehicle ran that day, with the stops it was measured passing. */
    public record DayTrip(String tripId, String line, String direction, String brigade, List<DayStop> stops) {}

    /** A vehicle's service day: its trips in the order it ran them. */
    public record VehicleDay(String vehicle, String date, List<DayTrip> trips) {}

    /** One vehicle's work on one brigade of a line: its trips in order. */
    public record LineRun(String brigade, String vehicle, List<DayTrip> trips) {}

    /** A line's service day, brigade by brigade. */
    public record LineDay(String line, String date, List<LineRun> runs) {}

    /** A vehicle's run of one line on a day (brigade, first and last passage), for picking a bus by its line. */
    public record DayVehicle(String line, String brigade, String vehicle, String from, String to) {}

    /** The runs measured on a service day, by line, for picking one. */
    public record DayVehicles(String date, List<DayVehicle> vehicles) {}

    public record RouteStop(String name, double lat, double lon, boolean requestStop) {}

    /** {@code points}: the main shape; {@code variants}: the direction's other shapes, most used first. */
    public record Route(String line, String directionId, String headsign, List<double[]> points,
                        List<List<double[]>> variants, List<RouteStop> stops) {}

    public record Routes(List<Route> routes) {}

    public record Basemap(String url, String subdomains, String attribution, int maxNativeZoom, boolean dimmed) {}
}
