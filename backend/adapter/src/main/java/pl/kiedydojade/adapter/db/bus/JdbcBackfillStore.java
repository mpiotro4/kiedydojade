package pl.kiedydojade.adapter.db.bus;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.bus.StoredPosition;
import pl.kiedydojade.core.bus.port.BackfillStore;
import pl.kiedydojade.domain.enums.Language;

/** Reads stored positions and writes better matches back to the {@code positions} and {@code stop_passages} tables. */
public final class JdbcBackfillStore implements BackfillStore {
    private static final String UPDATE = """
            UPDATE positions SET our_trip_id = ?, match_status = ?, match_reason = ?, matcher_version = ?
            WHERE vehicle = ? AND gps_time = ? AND our_trip_id IS NULL""";

    private final JdbcTemplate jdbc;
    private final JdbcObservationStore observations;
    private final TransactionTemplate tx;

    public JdbcBackfillStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.observations = new JdbcObservationStore(jdbc);
        this.tx = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
    }

    @Override
    public List<StoredPosition> positions(Instant from, Instant to) {
        return jdbc.query("""
                SELECT vehicle, line, brigade, gps_time, ST_Y(geom) AS lat, ST_X(geom) AS lon, our_trip_id, rt_trip_id
                FROM positions WHERE filter_status = 'ok' AND gps_time >= ? AND gps_time < ?
                ORDER BY gps_time, vehicle""", (rs, n) -> new StoredPosition(
                new Reading(rs.getString("vehicle"), rs.getString("line"), rs.getString("brigade"),
                        rs.getTimestamp("gps_time").toInstant(), rs.getDouble("lat"), rs.getDouble("lon")),
                rs.getString("our_trip_id"), rs.getString("rt_trip_id")), Timestamp.from(from), Timestamp.from(to));
    }

    @Override
    public int apply(List<Observation> rematched, List<Observation> withPassages) {
        return tx.execute(status -> {
            int changed = 0;
            if (!rematched.isEmpty()) {
                for (int[] batch : jdbc.batchUpdate(UPDATE, rematched, 1000, (ps, o) -> {
                    var st = o.status();
                    int i = 1;
                    ps.setString(i++, o.ourTripId());
                    ps.setString(i++, st.status().code());
                    ps.setString(i++, st.reason().isEmpty() ? null : st.reason().text(Language.DEFAULT));
                    ps.setInt(i++, o.matcherVersion());
                    ps.setString(i++, o.reading().vehicle());
                    ps.setTimestamp(i, Timestamp.from(o.reading().time()));
                })) {
                    for (int n : batch) {
                        changed += Math.max(n, 0);
                    }
                }
            }
            List<Observation> all = new ArrayList<>(rematched);
            all.addAll(withPassages);
            observations.savePassages(all);
            return changed;
        });
    }
}
