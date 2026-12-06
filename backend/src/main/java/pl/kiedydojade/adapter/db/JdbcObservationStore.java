package pl.kiedydojade.adapter.db;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import pl.kiedydojade.domain.model.AgreementStats;
import pl.kiedydojade.domain.model.AgreementStats.Counts;
import pl.kiedydojade.domain.model.AgreementStats.FilterCount;
import pl.kiedydojade.domain.model.AgreementStats.Mismatch;
import pl.kiedydojade.domain.model.AgreementStats.ReasonCount;
import pl.kiedydojade.domain.model.AgreementStats.StatusAgreement;
import pl.kiedydojade.domain.model.Observation;
import pl.kiedydojade.domain.port.ObservationStore;

/** Observations in PostgreSQL/PostGIS: the {@code positions} table, plain JDBC. */
public final class JdbcObservationStore implements ObservationStore {
    private static final String INSERT = """
            INSERT INTO positions (fetched_at, vehicle, line, brigade, gps_time, geom, filter_status, our_trip_id,
                                   match_status, match_reason, matcher_version, rt_trip_id, rt_time)
            VALUES (?, ?, ?, ?, ?, ST_SetSRID(ST_MakePoint(?, ?), 4326), ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (vehicle, gps_time) DO NOTHING""";

    private final JdbcTemplate jdbc;
    private final JdbcClient sql;

    public JdbcObservationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.sql = JdbcClient.create(jdbc);
    }

    @Override
    public void save(List<Observation> observations) {
        if (observations.isEmpty()) {
            return;
        }
        jdbc.batchUpdate(INSERT, observations, observations.size(), (ps, o) -> {
            var r = o.reading();
            var st = o.status();
            int i = 1;
            ps.setTimestamp(i++, ts(o.fetchedAt()));
            ps.setString(i++, r.vehicle());
            ps.setString(i++, r.line());
            ps.setString(i++, r.brigade());
            ps.setTimestamp(i++, ts(r.time()));
            ps.setDouble(i++, r.lon());
            ps.setDouble(i++, r.lat());
            ps.setString(i++, o.filter().code());
            ps.setString(i++, o.ourTripId());
            ps.setString(i++, st != null ? st.status().code() : null);
            ps.setString(i++, st != null && !st.reason().isEmpty() ? st.reason() : null);
            ps.setInt(i++, o.matcherVersion());
            ps.setString(i++, o.rtTripId());
            ps.setTimestamp(i, o.rt() != null ? ts(o.rt().time()) : null);
        });
    }

    private static Timestamp ts(Instant t) {
        return Timestamp.from(t);
    }

    @Override
    public AgreementStats agreement(Instant since) {
        String sinceOnly = since != null ? " WHERE gps_time >= :since" : "";

        Counts counts = query("""
                SELECT COUNT(*) AS total,
                       COUNT(*) FILTER (WHERE our_trip_id IS NOT NULL AND rt_trip_id IS NOT NULL) AS both,
                       COUNT(*) FILTER (WHERE our_trip_id IS NOT NULL AND our_trip_id = rt_trip_id) AS agree,
                       COUNT(*) FILTER (WHERE our_trip_id IS NOT NULL AND rt_trip_id IS NOT NULL
                                          AND our_trip_id <> rt_trip_id) AS disagree,
                       COUNT(*) FILTER (WHERE our_trip_id IS NOT NULL AND rt_trip_id IS NULL) AS only_ours,
                       COUNT(*) FILTER (WHERE our_trip_id IS NULL AND rt_trip_id IS NOT NULL) AS only_rt,
                       COUNT(*) FILTER (WHERE our_trip_id IS NULL AND rt_trip_id IS NULL) AS neither,
                       MIN(gps_time) AS first, MAX(gps_time) AS last
                FROM positions WHERE {where}""", since,
                (rs, n) -> new Counts(rs.getLong("total"), rs.getLong("both"), rs.getLong("agree"),
                        rs.getLong("disagree"), rs.getLong("only_ours"), rs.getLong("only_rt"), rs.getLong("neither"),
                        instant(rs.getTimestamp("first")), instant(rs.getTimestamp("last")))).getFirst();

        List<StatusAgreement> byStatus = query("""
                SELECT match_status, COUNT(*) AS n,
                       COUNT(*) FILTER (WHERE our_trip_id = rt_trip_id) AS agree,
                       COUNT(*) FILTER (WHERE rt_trip_id IS NOT NULL) AS with_rt
                FROM positions WHERE {where} GROUP BY match_status""", since,
                (rs, n) -> new StatusAgreement(rs.getString("match_status"), rs.getLong("n"), rs.getLong("agree"),
                        rs.getLong("with_rt")));

        // one example per run of consecutive mismatches (vehicle, our, rt)
        List<Mismatch> mismatches = query("""
                SELECT vehicle, MIN(brigade) AS brigade, our_trip_id, rt_trip_id, MIN(match_status) AS match_status,
                       MIN(gps_time) AS from_time, MAX(gps_time) AS to_time, COUNT(*) AS n,
                       MIN(ST_Y(geom)) AS lat, MIN(ST_X(geom)) AS lon
                FROM positions
                WHERE {where}
                  AND our_trip_id IS NOT NULL AND rt_trip_id IS NOT NULL AND our_trip_id <> rt_trip_id
                GROUP BY vehicle, our_trip_id, rt_trip_id
                ORDER BY from_time DESC LIMIT 30""", since,
                (rs, n) -> new Mismatch(rs.getString("vehicle"), rs.getString("brigade"), rs.getString("our_trip_id"),
                        rs.getString("rt_trip_id"), rs.getString("match_status"), instant(rs.getTimestamp("from_time")),
                        instant(rs.getTimestamp("to_time")), rs.getLong("n"), rs.getDouble("lat"), rs.getDouble("lon")));

        List<ReasonCount> unmatched = query("""
                SELECT match_reason, COUNT(*) AS n FROM positions
                WHERE {where} AND our_trip_id IS NULL GROUP BY match_reason ORDER BY n DESC LIMIT 20""", since,
                (rs, n) -> new ReasonCount(rs.getString("match_reason"), rs.getLong("n")));

        List<FilterCount> filtered = query("SELECT filter_status, COUNT(*) AS n FROM positions" + sinceOnly
                + " GROUP BY filter_status", since,
                (rs, n) -> new FilterCount(rs.getString("filter_status"), rs.getLong("n")));

        return new AgreementStats(counts, byStatus, mismatches, unmatched, filtered);
    }

    private <T> List<T> query(String text, Instant since, org.springframework.jdbc.core.RowMapper<T> mapper) {
        var spec = sql.sql(text.replace("{where}", where(since)));
        if (since != null) {
            spec = spec.param("since", ts(since));
        }
        return spec.query(mapper).list();
    }

    private static String where(Instant since) {
        return "filter_status = 'ok'" + (since != null ? " AND gps_time >= :since" : "");
    }

    private static Instant instant(Timestamp t) {
        return t != null ? t.toInstant() : null;
    }
}
