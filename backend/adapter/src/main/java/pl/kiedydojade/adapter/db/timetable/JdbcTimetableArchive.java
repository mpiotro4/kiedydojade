package pl.kiedydojade.adapter.db.timetable;

import java.sql.Timestamp;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pl.kiedydojade.adapter.db.ShapeCodec;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.core.timetable.port.TimetableArchive;

/** The day's timetable in PostgreSQL: {@code timetable_trips} and {@code timetable_stop_times}. */
public final class JdbcTimetableArchive implements TimetableArchive {
    private static final Logger log = LoggerFactory.getLogger(JdbcTimetableArchive.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public JdbcTimetableArchive(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
    }

    @Override
    public void save(LocalDate serviceDate, Collection<Trip> trips, java.util.Map<String, Polyline> shapes) {
        if (trips.isEmpty()) {   // the feed does not have that day: keep what was saved earlier
            log.warn("Timetable of {} has no trips in the feed: keeping what was saved earlier", serviceDate);
            return;
        }
        List<String> lines = trips.stream().map(Trip::line).distinct().toList();
        record StopRow(Trip trip, StopTime stop) {}
        List<StopRow> stops = trips.stream().flatMap(t -> t.stops().stream().map(s -> new StopRow(t, s))).toList();

        var used = trips.stream().map(Trip::shapeId).distinct().filter(shapes::containsKey).toList();

        tx.executeWithoutResult(status -> {
            for (String id : used) {   // a shape is stored once; the latest one wins
                jdbc.update("""
                        INSERT INTO timetable_shapes (shape_id, points) VALUES (?, ?::jsonb)
                        ON CONFLICT (shape_id) DO UPDATE SET points = EXCLUDED.points, saved_at = now()""",
                        id, ShapeCodec.encode(shapes.get(id)));
            }
            for (String line : lines) {   // stop times go with their trips (ON DELETE CASCADE)
                jdbc.update("DELETE FROM timetable_trips WHERE service_date = ? AND line = ?", serviceDate, line);
            }
            jdbc.batchUpdate("""
                    INSERT INTO timetable_trips (service_date, trip_id, service_id, line, brigade, direction_id, headsign,
                                                 variant, shape_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""", trips, trips.size(), (ps, t) -> {
                int i = 1;
                ps.setObject(i++, t.serviceDate());
                ps.setString(i++, t.tripId());
                ps.setString(i++, t.serviceId());
                ps.setString(i++, t.line());
                ps.setString(i++, t.brigade());
                ps.setString(i++, t.directionId());
                ps.setString(i++, t.headsign());
                ps.setString(i++, t.variant());
                ps.setString(i, t.shapeId());
            });
            jdbc.batchUpdate("""
                    INSERT INTO timetable_stop_times (service_date, trip_id, seq, stop_id, stop_name, stop_lat, stop_lon,
                                                      arrival, departure, along_m, request_stop)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", stops, 1000, (ps, row) -> {
                StopTime s = row.stop();
                int i = 1;
                ps.setObject(i++, row.trip().serviceDate());
                ps.setString(i++, row.trip().tripId());
                ps.setInt(i++, s.seq());
                ps.setString(i++, s.stopId());
                ps.setString(i++, s.name());
                ps.setDouble(i++, s.lat());
                ps.setDouble(i++, s.lon());
                ps.setTimestamp(i++, Timestamp.from(s.arr()));
                ps.setTimestamp(i++, Timestamp.from(s.dep()));
                ps.setDouble(i++, s.alongM());
                ps.setBoolean(i, s.requestStop());
            });
        });
        log.info("Saved the timetable of {}: {} trips, {} stop times, {} shapes", serviceDate, trips.size(), stops.size(),
                used.size());
    }
}
