package pl.kiedydojade.adapter.db.timetable;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import pl.kiedydojade.adapter.db.ShapeCodec;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.core.timetable.port.TimetableSource;

/**
 * The timetable of a past day as the app saved it ({@code timetable_trips}, {@code timetable_stop_times},
 * {@code timetable_shapes}), for when the feed no longer has that day. As the feed does: the day plus the
 * previous day's trips that run past midnight. Shapes were only saved from V5 on, and the feed's shape ids change
 * with its version, so an older trip without a saved shape gets a line through its stops: coarser, but it matches.
 */
public final class JdbcArchivedTimetable implements TimetableSource {
    private static final Logger log = LoggerFactory.getLogger(JdbcArchivedTimetable.class);

    private final JdbcTemplate jdbc;

    public JdbcArchivedTimetable(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Timetable forDay(LocalDate day) {
        return load(day.minusDays(1)).merge(load(day));
    }

    /** The stops joined by straight lines, each at the along-distance the timetable gives it; null if under 2 usable stops. */
    static Polyline throughStops(List<StopTime> stops) {
        List<double[]> pts = new ArrayList<>();
        List<Double> along = new ArrayList<>();
        for (StopTime s : stops) {
            if (!along.isEmpty() && s.alongM() <= along.getLast()) {   // same place twice: keep the first
                continue;
            }
            pts.add(new double[] {s.lat(), s.lon()});
            along.add(s.alongM());
        }
        return pts.size() < 2 ? null : new Polyline(pts, along.stream().mapToDouble(Double::doubleValue).toArray());
    }

    Timetable load(LocalDate day) {
        record Head(String tripId, String serviceId, String line, String brigade, String directionId, String headsign,
                    String variant, String shapeId) {}
        List<Head> heads = jdbc.query("""
                SELECT trip_id, service_id, line, brigade, direction_id, headsign, variant, shape_id
                FROM timetable_trips WHERE service_date = ? ORDER BY trip_id""", (rs, n) -> new Head(
                rs.getString("trip_id"), rs.getString("service_id"), rs.getString("line"), rs.getString("brigade"),
                rs.getString("direction_id"), rs.getString("headsign"), rs.getString("variant"), rs.getString("shape_id")),
                day);
        if (heads.isEmpty()) {
            return new Timetable(List.of(), Map.of());
        }
        Map<String, List<StopTime>> stops = new HashMap<>();
        jdbc.query("""
                SELECT trip_id, seq, stop_id, stop_name, stop_lat, stop_lon, arrival, departure, along_m, request_stop
                FROM timetable_stop_times WHERE service_date = ? ORDER BY trip_id, seq""", rs -> {
            stops.computeIfAbsent(rs.getString("trip_id"), k -> new ArrayList<>()).add(new StopTime(rs.getInt("seq"),
                    rs.getString("stop_id"), rs.getString("stop_name"), rs.getDouble("stop_lat"), rs.getDouble("stop_lon"),
                    rs.getTimestamp("arrival").toInstant(), rs.getTimestamp("departure").toInstant(),
                    rs.getDouble("along_m"), rs.getBoolean("request_stop")));
        }, day);

        Map<String, Polyline> shapes = new LinkedHashMap<>();
        jdbc.query("SELECT shape_id, points::text AS points FROM timetable_shapes", rs -> {
            try {
                shapes.put(rs.getString("shape_id"), ShapeCodec.decode(rs.getString("points")));
            } catch (IllegalArgumentException e) {
                log.warn("Shape {} in the archive is unreadable: {}", rs.getString("shape_id"), e.getMessage());
            }
        });

        // a shape the table does not have (feed shape ids change with every version): a line through the stops
        // of the longest trip that used it. Coarser than the road, but on the same along-scale as the stop times.
        Map<String, List<StopTime>> longest = new HashMap<>();
        for (Head h : heads) {
            List<StopTime> st = stops.get(h.tripId());
            if (st != null && !shapes.containsKey(h.shapeId())
                    && (longest.get(h.shapeId()) == null || longest.get(h.shapeId()).size() < st.size())) {
                longest.put(h.shapeId(), st);
            }
        }
        Map<String, Polyline> approx = new HashMap<>();
        longest.forEach((id, st) -> {
            Polyline line = throughStops(st);
            if (line != null) {
                approx.put(id, line);
            }
        });
        shapes.putAll(approx);

        List<Trip> trips = new ArrayList<>();
        int noShape = 0, noStops = 0;
        for (Head h : heads) {
            List<StopTime> st = stops.get(h.tripId());
            if (st == null || st.size() < 2) {
                noStops++;
            } else if (!shapes.containsKey(h.shapeId())) {
                noShape++;
            } else {
                trips.add(new Trip(h.tripId(), h.line(), day, h.serviceId(), h.brigade(), h.directionId(), h.headsign(),
                        h.variant(), h.shapeId(), List.copyOf(st)));
            }
        }
        log.info("Archived timetable of {}: {} trips ({} left out: {} without a usable shape, {} without stops); "
                + "{} shapes not saved, drawn through the stops instead", day, trips.size(), noShape + noStops, noShape,
                noStops, approx.size());
        return new Timetable(trips, shapes);
    }
}
