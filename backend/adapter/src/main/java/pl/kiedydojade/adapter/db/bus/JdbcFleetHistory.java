package pl.kiedydojade.adapter.db.bus;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import pl.kiedydojade.adapter.db.ShapeCodec;
import pl.kiedydojade.domain.bus.FleetBus;
import pl.kiedydojade.domain.bus.VehiclePassage;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.timetable.TripSchedule;
import pl.kiedydojade.core.bus.port.FleetHistory;

/** The time selector's data: {@code positions}/{@code stop_passages} for the past, {@code timetable_*} for the plan. */
public final class JdbcFleetHistory implements FleetHistory {
    /** GPS readings come every 20-40 s; a bus not heard from for longer than this was not on the map then. */
    static final Duration MAX_AGE = Duration.ofSeconds(120);

    private final JdbcClient sql;

    public JdbcFleetHistory(JdbcTemplate jdbc) {
        this.sql = JdbcClient.create(jdbc);
    }

    @Override
    public List<FleetBus> recordedAt(Instant at) {
        return recordedAt(List.of(at)).getFirst();
    }

    /** All the moments in one query: each is answered as {@link #recordedAt(Instant)} would, inside the database. */
    @Override
    public List<List<FleetBus>> recordedAt(List<Instant> moments) {
        if (moments.isEmpty()) {
            return List.of();
        }
        record Row(int frame, FleetBus bus) {}
        List<Row> rows = sql.sql("""
                WITH m AS (SELECT n::int - 1 AS frame, ts, (ts AT TIME ZONE 'Europe/Warsaw')::date AS day
                           FROM unnest(string_to_array(:moments, ',')::timestamptz[]) WITH ORDINALITY AS u(ts, n))
                SELECT m.frame, p.vehicle, p.line, p.brigade, p.gps_time, ST_Y(p.geom) AS lat, ST_X(p.geom) AS lon,
                       p.our_trip_id, p.match_status, t.headsign, t.direction_id,
                       sp.delay_min, sp.scheduled, sp.actual, st.stop_name
                FROM m
                CROSS JOIN LATERAL (SELECT DISTINCT ON (vehicle) *
                                    FROM positions
                                    WHERE gps_time <= m.ts AND gps_time > m.ts - make_interval(secs => :maxAge)
                                      AND filter_status = 'ok'
                                    ORDER BY vehicle, gps_time DESC) p
                LEFT JOIN LATERAL (SELECT * FROM timetable_trips x
                                   WHERE x.trip_id = p.our_trip_id AND x.service_date <= m.day
                                   ORDER BY x.service_date DESC LIMIT 1) t ON true
                LEFT JOIN LATERAL (SELECT * FROM stop_passages s
                                   WHERE s.service_date = t.service_date AND s.trip_id = t.trip_id AND s.actual <= m.ts
                                   ORDER BY s.seq DESC LIMIT 1) sp ON true
                LEFT JOIN timetable_stop_times st
                       ON st.service_date = sp.service_date AND st.trip_id = sp.trip_id AND st.seq = sp.seq
                ORDER BY m.frame, p.line, p.brigade, p.vehicle""")
                .param("moments", String.join(",", moments.stream().map(Instant::toString).toList()))
                .param("maxAge", MAX_AGE.toSeconds())
                .query((rs, n) -> new Row(rs.getInt("frame"), new FleetBus(rs.getString("line"), rs.getString("brigade"),
                        rs.getString("vehicle"), rs.getDouble("lat"), rs.getDouble("lon"),
                        rs.getTimestamp("gps_time").toInstant(), rs.getString("our_trip_id"), rs.getString("headsign"),
                        rs.getString("direction_id"),
                        rs.getString("our_trip_id") == null ? "unmatched" : rs.getString("match_status"),
                        rs.getObject("delay_min") == null ? null : rs.getDouble("delay_min"),
                        rs.getString("stop_name"), instant(rs.getTimestamp("scheduled")),
                        instant(rs.getTimestamp("actual")))))
                .list();
        List<List<FleetBus>> out = new ArrayList<>();
        for (int i = 0; i < moments.size(); i++) {
            out.add(new ArrayList<>());
        }
        rows.forEach(r -> out.get(r.frame()).add(r.bus()));
        return out;
    }

    @Override
    public List<FleetBus> scheduledAt(Instant at) {
        return scheduledAt(List.of(at)).getFirst();
    }

    /**
     * One query for the stop times of every trip that can be on the road at any of the moments, one for their
     * shapes; each moment is then placed in memory. At a moment a trip is between the last stop it has left and
     * the next one; a trip that has not left its first stop or has left its last one is not on the road.
     */
    @Override
    public List<List<FleetBus>> scheduledAt(List<Instant> moments) {
        if (moments.isEmpty()) {
            return List.of();
        }
        Instant first = moments.stream().min(Instant::compareTo).orElseThrow();
        Instant last = moments.stream().max(Instant::compareTo).orElseThrow();
        LocalDate firstDay = Times.local(first).toLocalDate(), lastDay = Times.local(last).toLocalDate();
        record Stop(int seq, String name, double lat, double lon, Instant departure, Instant arrival, double along) {}
        record Trip(LocalDate day, String line, String brigade, String tripId, String directionId, String headsign,
                    String shapeId, List<Stop> stops) {}
        Map<String, Trip> trips = new LinkedHashMap<>();
        sql.sql("""
                SELECT t.service_date, t.line, t.brigade, t.trip_id, t.direction_id, t.headsign, t.shape_id,
                       s.seq, s.stop_name, s.stop_lat, s.stop_lon, s.departure, s.arrival, s.along_m
                FROM timetable_trips t
                JOIN timetable_stop_times s ON s.service_date = t.service_date AND s.trip_id = t.trip_id
                WHERE t.service_date BETWEEN :prev AND :day
                  AND EXISTS (SELECT 1 FROM timetable_stop_times x
                              WHERE x.service_date = t.service_date AND x.trip_id = t.trip_id AND x.departure <= :last)
                  AND EXISTS (SELECT 1 FROM timetable_stop_times x
                              WHERE x.service_date = t.service_date AND x.trip_id = t.trip_id AND x.departure > :first)
                ORDER BY t.service_date, t.trip_id, s.seq""")
                .param("prev", firstDay.minusDays(1)).param("day", lastDay)
                .param("first", Timestamp.from(first)).param("last", Timestamp.from(last))
                .query((rs, n) -> {
                    LocalDate day = rs.getObject("service_date", LocalDate.class);
                    String tripId = rs.getString("trip_id"), line = rs.getString("line"), brigade = rs.getString("brigade"),
                            directionId = rs.getString("direction_id"), headsign = rs.getString("headsign"),
                            shapeId = rs.getString("shape_id");
                    trips.computeIfAbsent(day + "/" + tripId, k -> new Trip(day, line, brigade, tripId, directionId,
                                    headsign, shapeId, new ArrayList<>()))
                            .stops().add(new Stop(rs.getInt("seq"), rs.getString("stop_name"), rs.getDouble("stop_lat"),
                                    rs.getDouble("stop_lon"), rs.getTimestamp("departure").toInstant(),
                                    rs.getTimestamp("arrival").toInstant(), rs.getDouble("along_m")));
                    return null;
                })
                .list();
        Map<String, Polyline> shapes = shapes(trips.values().stream().map(Trip::shapeId)
                .filter(java.util.Objects::nonNull).distinct().toList());

        record Leg(Trip trip, Stop from, Stop to) {}
        List<List<FleetBus>> out = new ArrayList<>();
        for (Instant at : moments) {
            LocalDate day = Times.local(at).toLocalDate();
            List<Leg> legs = new ArrayList<>();
            for (Trip trip : trips.values()) {
                if (trip.day().isBefore(day.minusDays(1)) || trip.day().isAfter(day)) {
                    continue;
                }
                // the last stop (by sequence) already left, and the one after it
                int a = -1;
                for (int i = 0; i < trip.stops().size(); i++) {
                    if (!trip.stops().get(i).departure().isAfter(at)) {
                        a = i;
                    }
                }
                if (a >= 0 && a + 1 < trip.stops().size()) {
                    legs.add(new Leg(trip, trip.stops().get(a), trip.stops().get(a + 1)));
                }
            }
            legs.sort(Comparator.comparing((Leg l) -> l.trip().line()).thenComparing(l -> l.trip().brigade())
                    .thenComparing(l -> l.from().departure()));
            out.add(legs.stream().map(l -> {
                Trip t = l.trip();
                Stop from = l.from(), to = l.to();
                double span = Times.seconds(from.departure(), to.arrival());
                double f = span <= 0 ? 1 : Math.clamp(Times.seconds(from.departure(), at) / span, 0, 1);
                // on the route shape between the two stops; a straight line if the shape was not stored
                Polyline shape = t.shapeId() == null ? null : shapes.get(t.shapeId());
                double lat = from.lat() + (to.lat() - from.lat()) * f, lon = from.lon() + (to.lon() - from.lon()) * f;
                // direction of travel: along the shape there, else from this stop towards the next
                double bearing = Math.toDegrees(Math.atan2((to.lon() - from.lon()) * Math.cos(Math.toRadians(from.lat())),
                        to.lat() - from.lat()));
                if (shape != null && to.along() > from.along()) {
                    double along = from.along() + (to.along() - from.along()) * f;
                    double[] ll = shape.latLonAt(along);
                    lat = ll[0];
                    lon = ll[1];
                    bearing = shape.bearingAt(along);
                }
                return new FleetBus(t.line(), t.brigade(), null, lat, lon, at, t.tripId(), t.headsign(),
                        t.directionId(), "scheduled", null, from.name(), from.departure(), null,
                        Math.round(((bearing % 360) + 360) % 360));
            }).toList());
        }
        return out;
    }

    @Override
    public Optional<TripSchedule> tripAt(String tripId, Instant at) {
        LocalDate day = Times.local(at).toLocalDate();
        record Row(String line, String headsign, String directionId, String brigade, String shapeId,
                   TripSchedule.Stop stop) {}
        List<Row> rows = sql.sql("""
                SELECT t.line, t.headsign, t.direction_id, t.brigade, t.shape_id, s.seq, s.stop_id, s.stop_name, s.request_stop, s.stop_lat,
                       s.stop_lon, s.departure, sp.actual, sp.method, sp.delay_min
                FROM (SELECT * FROM timetable_trips WHERE trip_id = :trip AND service_date <= :day
                      ORDER BY service_date DESC LIMIT 1) t
                JOIN timetable_stop_times s ON s.service_date = t.service_date AND s.trip_id = t.trip_id
                LEFT JOIN stop_passages sp ON sp.service_date = s.service_date AND sp.trip_id = s.trip_id
                                          AND sp.seq = s.seq AND sp.actual <= :at
                ORDER BY s.seq""")
                .param("trip", tripId).param("day", day).param("at", Timestamp.from(at))
                .query((rs, n) -> new Row(rs.getString("line"), rs.getString("headsign"), rs.getString("direction_id"),
                        rs.getString("brigade"), rs.getString("shape_id"), new TripSchedule.Stop(rs.getInt("seq"), rs.getString("stop_id"), rs.getString("stop_name"),
                        rs.getBoolean("request_stop"), rs.getDouble("stop_lat"), rs.getDouble("stop_lon"),
                        rs.getTimestamp("departure").toInstant(), instant(rs.getTimestamp("actual")),
                        rs.getString("method"), rs.getObject("delay_min") == null ? null : rs.getDouble("delay_min"))))
                .list();
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        Row first = rows.getFirst();
        Polyline shape = shapes(List.of(first.shapeId())).get(first.shapeId());
        List<double[]> line = shape == null ? List.of() : shape.latLons();
        return Optional.of(new TripSchedule(tripId, first.line(), first.headsign(), first.directionId(),
                first.brigade(), rows.stream().map(Row::stop).toList(), line));
    }

    /**
     * The vehicle's passages of the day with each trip's line and headsign, and per stop the kept forecast issued
     * closest to 15 minutes before the bus came (what the trip panel compares the bus with).
     */
    @Override
    public List<VehiclePassage> vehicleDay(String vehicle, LocalDate day) {
        return sql.sql("""
                SELECT sp.service_date, sp.trip_id, sp.line, sp.brigade, sp.seq, sp.scheduled, sp.actual, sp.delay_min,
                       coalesce(t.headsign, '') AS headsign, coalesce(st.stop_name, sp.stop_id) AS stop_name,
                       f.predicted, f.p10, f.p90
                FROM stop_passages sp
                LEFT JOIN timetable_trips t ON t.service_date = sp.service_date AND t.trip_id = sp.trip_id
                LEFT JOIN timetable_stop_times st
                       ON st.service_date = sp.service_date AND st.trip_id = sp.trip_id AND st.seq = sp.seq
                LEFT JOIN LATERAL (SELECT predicted, p10, p90 FROM forecasts x
                                   WHERE x.service_date = sp.service_date AND x.trip_id = sp.trip_id AND x.seq = sp.seq
                                   ORDER BY abs(extract(epoch FROM (sp.actual - interval '15 minutes' - x.issued_at)))
                                   LIMIT 1) f ON true
                WHERE sp.vehicle = :vehicle AND sp.service_date = :day
                ORDER BY sp.actual, sp.seq""")
                .param("vehicle", vehicle).param("day", day)
                .query((rs, n) -> new VehiclePassage(rs.getObject("service_date", LocalDate.class),
                        rs.getString("trip_id"), rs.getString("line"), rs.getString("headsign"), rs.getString("brigade"),
                        rs.getInt("seq"), rs.getString("stop_name"), rs.getTimestamp("scheduled").toInstant(),
                        rs.getTimestamp("actual").toInstant(), rs.getDouble("delay_min"),
                        instant(rs.getTimestamp("predicted")), instant(rs.getTimestamp("p10")),
                        instant(rs.getTimestamp("p90"))))
                .list();
    }

    @Override
    public List<LinePassage> lineDay(String line, LocalDate day) {
        return sql.sql("""
                SELECT sp.vehicle, sp.service_date, sp.trip_id, sp.line, sp.brigade, sp.seq, sp.scheduled, sp.actual,
                       sp.delay_min, coalesce(t.headsign, '') AS headsign, coalesce(st.stop_name, sp.stop_id) AS stop_name
                FROM stop_passages sp
                LEFT JOIN timetable_trips t ON t.service_date = sp.service_date AND t.trip_id = sp.trip_id
                LEFT JOIN timetable_stop_times st
                       ON st.service_date = sp.service_date AND st.trip_id = sp.trip_id AND st.seq = sp.seq
                WHERE sp.line = :line AND sp.service_date = :day
                ORDER BY length(sp.brigade), sp.brigade, sp.vehicle, sp.actual, sp.seq""")
                .param("line", line).param("day", day)
                .query((rs, n) -> new LinePassage(rs.getString("vehicle"), new VehiclePassage(
                        rs.getObject("service_date", LocalDate.class), rs.getString("trip_id"), rs.getString("line"),
                        rs.getString("headsign"), rs.getString("brigade"), rs.getInt("seq"), rs.getString("stop_name"),
                        rs.getTimestamp("scheduled").toInstant(), rs.getTimestamp("actual").toInstant(),
                        rs.getDouble("delay_min"), null, null, null)))
                .list();
    }

    @Override
    public List<DayRun> vehiclesOn(LocalDate day) {
        return sql.sql("""
                SELECT line, brigade, vehicle, min(actual) AS first, max(actual) AS last
                FROM stop_passages WHERE service_date = :day
                GROUP BY line, brigade, vehicle ORDER BY length(line), line, min(actual), vehicle""")
                .param("day", day)
                .query((rs, n) -> new DayRun(rs.getString("line"), rs.getString("brigade"), rs.getString("vehicle"),
                        rs.getTimestamp("first").toInstant(), rs.getTimestamp("last").toInstant()))
                .list();
    }

    /** The stored shapes with these ids; one that is missing or unreadable is simply left out (callers draw straight lines). */
    private Map<String, Polyline> shapes(List<String> ids) {
        Map<String, Polyline> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        sql.sql("SELECT shape_id, points::text AS points FROM timetable_shapes WHERE shape_id IN (:ids)")
                .param("ids", ids).query((rs, n) -> {
                    try {
                        out.put(rs.getString("shape_id"), ShapeCodec.decode(rs.getString("points")));
                    } catch (IllegalArgumentException e) {
                        // unreadable: fall back to straight lines
                    }
                    return null;
                }).list();
        return out;
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
