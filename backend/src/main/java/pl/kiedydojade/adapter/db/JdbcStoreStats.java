package pl.kiedydojade.adapter.db;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import pl.kiedydojade.domain.port.StoreStats;

/** Counts over {@code positions}, {@code stop_passages} and {@code timetable_trips}. */
public final class JdbcStoreStats implements StoreStats {
    private final JdbcTemplate jdbc;

    public JdbcStoreStats(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Stats read(LocalDate today) {
        Timestamp last = jdbc.queryForObject("SELECT MAX(fetched_at) FROM positions", Timestamp.class);
        Long hour = jdbc.queryForObject(
                "SELECT COUNT(*) FROM positions WHERE fetched_at > now() - interval '1 hour'", Long.class);
        Long vehicles = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT vehicle) FROM positions WHERE fetched_at > now() - interval '10 minutes'",
                Long.class);
        Long passages = jdbc.queryForObject("SELECT COUNT(*) FROM stop_passages WHERE service_date = ?", Long.class,
                today);
        List<LocalDate> days = jdbc.queryForList(
                "SELECT DISTINCT service_date FROM timetable_trips WHERE service_date >= ? ORDER BY service_date",
                LocalDate.class, today.minusDays(1));
        return new Stats(last == null ? null : last.toInstant(), hour == null ? 0 : hour, vehicles == null ? 0 : vehicles,
                passages == null ? 0 : passages, days);
    }
}
