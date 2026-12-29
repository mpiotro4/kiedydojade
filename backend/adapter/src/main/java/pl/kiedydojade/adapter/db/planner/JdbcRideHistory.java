package pl.kiedydojade.adapter.db.planner;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import pl.kiedydojade.core.planner.port.RideHistory;

/** Measured delays of earlier runs, from {@code stop_passages}. */
public final class JdbcRideHistory implements RideHistory {
    /** How far from its scheduled time a passage may be: only bounds the part of the index that is read. */
    private static final Duration EARLY = Duration.ofHours(1);
    private static final Duration LATE = Duration.ofHours(4);

    private final JdbcClient sql;

    public JdbcRideHistory(JdbcTemplate jdbc) {
        this.sql = JdbcClient.create(jdbc);
    }

    @Override
    public List<Double> delays(String line, String directionId, String stopId, List<Instant> scheduled) {
        if (scheduled.isEmpty()) {
            return List.of();
        }
        return sql.sql("""
                SELECT delay_min FROM stop_passages
                WHERE line = :line AND direction_id = :direction AND stop_id = :stop
                  AND actual BETWEEN :from AND :to AND scheduled IN (:scheduled)""")
                .param("line", line).param("direction", directionId).param("stop", stopId)
                .param("from", Timestamp.from(Collections.min(scheduled).minus(EARLY)))
                .param("to", Timestamp.from(Collections.max(scheduled).plus(LATE)))
                .param("scheduled", scheduled.stream().map(Timestamp::from).toList())
                .query(Double.class).list();
    }
}
