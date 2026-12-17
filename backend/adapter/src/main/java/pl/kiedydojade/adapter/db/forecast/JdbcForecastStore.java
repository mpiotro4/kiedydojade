package pl.kiedydojade.adapter.db.forecast;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import pl.kiedydojade.core.forecast.port.ForecastStore;
import pl.kiedydojade.domain.forecast.IssuedForecast;

/** The {@code forecasts} table (V4): one row per forecast issued. */
public final class JdbcForecastStore implements ForecastStore {
    private final JdbcTemplate jdbc;

    public JdbcForecastStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(List<IssuedForecast> forecasts) {
        jdbc.batchUpdate("""
                INSERT INTO forecasts (issued_at, service_date, trip_id, seq, model_version, predicted, p10, p90)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""", forecasts, 500, (ps, f) -> {
            ps.setTimestamp(1, Timestamp.from(f.issuedAt()));
            ps.setObject(2, f.serviceDate());
            ps.setString(3, f.tripId());
            ps.setInt(4, f.seq());
            ps.setString(5, f.model());
            ps.setTimestamp(6, Timestamp.from(f.predicted()));
            ps.setTimestamp(7, timestamp(f.p10()));
            ps.setTimestamp(8, timestamp(f.p90()));
        });
    }

    @Override
    public List<IssuedForecast> ofTrip(LocalDate serviceDate, String tripId) {
        return jdbc.query("""
                SELECT issued_at, seq, model_version, predicted, p10, p90 FROM forecasts
                WHERE service_date = ? AND trip_id = ? ORDER BY seq, issued_at""", (rs, n) -> new IssuedForecast(
                rs.getTimestamp("issued_at").toInstant(), serviceDate, tripId, rs.getInt("seq"),
                rs.getString("model_version"), rs.getTimestamp("predicted").toInstant(),
                instant(rs.getTimestamp("p10")), instant(rs.getTimestamp("p90"))), serviceDate, tripId);
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static Timestamp timestamp(Instant t) {
        return t == null ? null : Timestamp.from(t);
    }
}
