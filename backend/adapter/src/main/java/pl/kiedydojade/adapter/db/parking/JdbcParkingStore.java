package pl.kiedydojade.adapter.db.parking;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import pl.kiedydojade.domain.parking.ParkingProfilePoint;
import pl.kiedydojade.domain.parking.ParkingSample;
import pl.kiedydojade.domain.parking.ParkingSpot;
import pl.kiedydojade.core.parking.port.ParkingStore;

public final class JdbcParkingStore implements ParkingStore {
    private final JdbcTemplate jdbc;
    private final JdbcTemplate reads;

    public JdbcParkingStore(JdbcTemplate jdbc) {
        this(jdbc, jdbc);
    }

    /** {@code reads}: the connections of page requests, for everything but {@link #save}. */
    public JdbcParkingStore(JdbcTemplate jdbc, JdbcTemplate reads) {
        this.jdbc = jdbc;
        this.reads = reads;
    }

    @Override
    public void save(Instant at, List<ParkingSpot> spots) {
        for (var s : spots) {
            jdbc.update("""
                    INSERT INTO parking_lots (lot_id, name, capacity, lat, lon, seen_at) VALUES (?, ?, ?, ?, ?, ?)
                    ON CONFLICT (lot_id) DO UPDATE SET name = EXCLUDED.name,
                        capacity = COALESCE(EXCLUDED.capacity, parking_lots.capacity),
                        lat = COALESCE(EXCLUDED.lat, parking_lots.lat), lon = COALESCE(EXCLUDED.lon, parking_lots.lon),
                        seen_at = EXCLUDED.seen_at""", s.id(), s.name(), s.capacity(), s.lat(), s.lon(), Timestamp.from(at));
            jdbc.update("INSERT INTO parking_readings (lot_id, observed_at, free) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                    s.id(), Timestamp.from(at), s.free());
        }
    }

    @Override
    public List<Latest> latest() {
        return reads.query("""
                SELECT l.lot_id, l.name, l.capacity, l.lat, l.lon, r.free, r.observed_at
                FROM parking_lots l
                JOIN LATERAL (SELECT free, observed_at FROM parking_readings WHERE lot_id = l.lot_id
                              ORDER BY observed_at DESC LIMIT 1) r ON true
                ORDER BY l.name""", (rs, i) -> new Latest(new ParkingSpot(rs.getString("lot_id"), rs.getString("name"),
                (Integer) rs.getObject("capacity"), (Double) rs.getObject("lat"), (Double) rs.getObject("lon"),
                rs.getInt("free")), rs.getTimestamp("observed_at").toInstant()));
    }

    @Override
    public List<ParkingSample> samples(String lotId, Instant from, Instant to) {
        return reads.query("SELECT observed_at, free FROM parking_readings WHERE lot_id = ? AND observed_at >= ? "
                        + "AND observed_at < ? ORDER BY observed_at",
                (rs, i) -> new ParkingSample(rs.getTimestamp(1).toInstant(), rs.getInt(2)), lotId, Timestamp.from(from),
                Timestamp.from(to));
    }

    @Override
    public List<ParkingProfilePoint> profile(String lotId, int isoWeekday, int bucketMin) {
        return reads.query("""
                WITH r AS (SELECT free, observed_at AT TIME ZONE 'Europe/Warsaw' AS local FROM parking_readings WHERE lot_id = ?)
                SELECT (extract(hour FROM local)::int * 60 + extract(minute FROM local)::int) / ? * ? AS slot,
                       avg(free) AS avg, percentile_cont(0.1) WITHIN GROUP (ORDER BY free) AS p10,
                       percentile_cont(0.9) WITHIN GROUP (ORDER BY free) AS p90, count(*) AS n
                FROM r WHERE extract(isodow FROM local)::int = ? GROUP BY slot ORDER BY slot""",
                (rs, i) -> new ParkingProfilePoint(rs.getInt("slot"), rs.getDouble("avg"), rs.getDouble("p10"),
                        rs.getDouble("p90"), rs.getInt("n")), lotId, bucketMin, bucketMin, isoWeekday);
    }

    @Override
    public int daysOf(String lotId, int isoWeekday) {
        Integer n = reads.queryForObject("""
                SELECT count(DISTINCT (observed_at AT TIME ZONE 'Europe/Warsaw')::date) FROM parking_readings
                WHERE lot_id = ? AND extract(isodow FROM observed_at AT TIME ZONE 'Europe/Warsaw')::int = ?""",
                Integer.class, lotId, isoWeekday);
        return n == null ? 0 : n;
    }
}
