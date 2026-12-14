package pl.kiedydojade.adapter.db.diagnostics;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import pl.kiedydojade.core.diagnostics.port.StoreStats;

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
                passages == null ? 0 : passages, days, storage());
    }

    private Storage storage() {
        Long db = jdbc.queryForObject("SELECT pg_database_size(current_database())", Long.class);
        // reltuples is the planner's estimate (-1 before the first analyze): counting a big positions table is too slow
        List<TableSize> tables = jdbc.query("""
                SELECT c.relname, GREATEST(c.reltuples, 0)::bigint AS rows, pg_total_relation_size(c.oid) AS total,
                       pg_relation_size(c.oid) AS data
                FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = 'public' AND c.relkind = 'r' AND c.relname <> 'spatial_ref_sys'
                ORDER BY total DESC""",
                (rs, i) -> new TableSize(rs.getString("relname"), rs.getLong("rows"), rs.getLong("total"),
                        rs.getLong("data")));
        Timestamp[] span = jdbc.queryForObject("SELECT MIN(gps_time), MAX(gps_time) FROM positions",
                (rs, i) -> new Timestamp[] {rs.getTimestamp(1), rs.getTimestamp(2)});
        List<DayCount> perDay = jdbc.query("""
                SELECT (gps_time AT TIME ZONE 'Europe/Warsaw')::date AS day, COUNT(*) AS n FROM positions
                WHERE gps_time > now() - interval '15 days' GROUP BY day ORDER BY day DESC LIMIT 14""",
                (rs, i) -> new DayCount(rs.getObject("day", LocalDate.class), rs.getLong("n")));
        return new Storage(db == null ? 0 : db, tables, span[0] == null ? null : span[0].toInstant(),
                span[1] == null ? null : span[1].toInstant(), perDay);
    }
}
