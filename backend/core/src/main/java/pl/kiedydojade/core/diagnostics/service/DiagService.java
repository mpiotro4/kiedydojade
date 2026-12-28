package pl.kiedydojade.core.diagnostics.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.enums.Language;
import pl.kiedydojade.domain.enums.MatchStatus;
import pl.kiedydojade.domain.enums.Precision;
import pl.kiedydojade.domain.enums.Presence;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.domain.bus.VehicleView;
import pl.kiedydojade.core.diagnostics.port.LogBook;
import pl.kiedydojade.core.diagnostics.port.StoreStats;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.core.bus.tracking.Processor;

/** What the diagnostics page shows: which buses the API returns, how polling is going, what the database holds, the log. */
@Service
public class DiagService {
    /** A GPS fix older than this is "stale" even if the API returned it in the latest poll. */
    private static final long STALE_GPS_S = 120;

    /** No new reading for this long and the outside monitor is told the collector is down. */
    private static final Duration MAX_SILENCE = Duration.ofMinutes(10);

    private final LiveTracking tracking;
    private final LogBook logs;
    private final StoreStats stats;
    private final KiedyProperties props;
    private final Clock clock;
    private final Instant startedAt;

    public DiagService(LiveTracking tracking, LogBook logs, StoreStats stats, KiedyProperties props, Clock clock) {
        this.tracking = tracking;
        this.logs = logs;
        this.stats = stats;
        this.props = props;
        this.clock = clock;
        this.startedAt = clock.instant();
    }

    /** For the public /health: see {@link LiveTracking#receivingData}. */
    public boolean healthy() {
        return tracking.receivingData(MAX_SILENCE);
    }

    public DiagJson.Diag diag(Language lang) {
        Instant now = clock.instant();
        var state = tracking.state();
        var health = tracking.health();
        Instant lastPoll = state.lastPoll();

        List<DiagJson.Vehicle> vehicles = new ArrayList<>();
        Map<String, VehicleView> latestByBrigade = new HashMap<>();   // newest sighting per line+brigade
        for (VehicleView v : state.views().values()) {
            latestByBrigade.merge(v.reading().line() + "/" + Timetable.brigadeKey(v.reading().brigade()), v,
                    (a, b) -> a.seenAt().isAfter(b.seenAt()) ? a : b);
            vehicles.add(vehicle(v, lastPoll, now, lang));
        }
        vehicles.sort(Comparator.comparing((DiagJson.Vehicle v) -> Presence.fromCode(v.presence()))
                .thenComparing(DiagJson.Vehicle::line).thenComparing(DiagJson.Vehicle::brigade));

        var silent = silent(state.timetable() == null ? List.<Trip>of() : List.copyOf(state.timetable().trips()), state,
                latestByBrigade, lastPoll, now);

        var poll = new DiagJson.Poll(iso(lastPoll), age(lastPoll, now), iso(health.lastSuccess()),
                age(health.lastSuccess(), now), health.failuresInARow(), state.lastError(),
                props.pollInterval().toSeconds(), health.recent().stream().limit(60).map(r -> new DiagJson.PollRow(
                        r.at().toString(), r.ok(), r.fetched(), r.stored(), r.duplicates(), r.stale(), r.gpsJumps(),
                        r.matched(), r.unmatched(), r.rtVehicles(), r.ms(), r.error())).toList());

        DiagJson.Db db = null;
        String dbError = null;
        try {
            var s = stats.read(Times.local(now).toLocalDate());
            db = new DiagJson.Db(iso(s.lastFetchedAt()), age(s.lastFetchedAt(), now), s.positionsLastHour(),
                    s.vehiclesLastTenMin(), s.passagesToday(), s.timetableDays().stream().map(Object::toString).toList(),
                    storage(s.storage()));
        } catch (RuntimeException e) {
            dbError = e.toString();
        }
        var rt = Runtime.getRuntime();
        var jvm = new DiagJson.Jvm((rt.totalMemory() - rt.freeMemory()) >> 20, rt.maxMemory() >> 20,
                Thread.activeCount());
        var cfg = new DiagJson.Config(props.lines(), props.pollInterval().toSeconds(), props.windows().stream()
                .map(w -> w.from() + "–" + w.to()).toList(), Processor.MATCHER_VERSION, props.timetableDaysAhead());
        var tt = new DiagJson.Timetable(health.timetableDay() == null ? null : health.timetableDay().toString(),
                health.timetableTrips(), iso(health.timetableLoadedAt()),
                health.timetableDates().stream().map(Object::toString).toList(), tracking.hasTimetableForToday());
        return new DiagJson.Diag(now.toString(), startedAt.toString(), Duration.between(startedAt, now).toSeconds(), jvm,
                cfg, poll, vehicles, silent, tt, db, dbError);
    }

    public List<DiagJson.LogLine> logs(String level, int limit) {
        return logs.recent(level, limit).stream()
                .map(e -> new DiagJson.LogLine(e.at().toString(), e.level(), e.logger(), e.message())).toList();
    }

    private static DiagJson.Storage storage(StoreStats.Storage s) {
        Double span = s.oldestPosition() == null ? null
                : Duration.between(s.oldestPosition(), s.newestPosition()).toSeconds() / 86400.0;
        long positionsBytes = s.tables().stream().filter(t -> t.name().equals("positions"))
                .mapToLong(StoreStats.TableSize::totalBytes).sum();
        Long growth = span == null || span < 1 ? null : Math.round(positionsBytes / span);
        return new DiagJson.Storage(s.databaseBytes(), s.tables().stream().map(t -> new DiagJson.Table(t.name(), t.rows(),
                t.totalBytes(), t.dataBytes())).toList(), iso(s.oldestPosition()), iso(s.newestPosition()),
                span == null ? null : Precision.TENTH.round(span), growth,
                s.positionsPerDay().stream().map(d -> new DiagJson.DayCount(d.day().toString(), d.positions())).toList());
    }

    private DiagJson.Vehicle vehicle(VehicleView v, Instant lastPoll, Instant now, Language lang) {
        var r = v.reading();
        boolean inLatest = lastPoll != null && !v.seenAt().isBefore(lastPoll);
        long gpsAge = Duration.between(r.time(), now).toSeconds();
        String presence = Presence.of(inLatest, gpsAge > STALE_GPS_S).code();
        var st = v.status();
        Boolean rtAgrees = v.rt() == null || st == null || st.trip() == null ? null
                : v.rt().tripId().equals(st.trip().tripId());
        return new DiagJson.Vehicle(r.vehicle(), r.line(), r.brigade(), presence, r.time().toString(), gpsAge,
                v.seenAt().toString(), Duration.between(v.seenAt(), now).toSeconds(),
                st == null ? null : st.status().code(), st == null ? null : st.reason().text(lang),
                st == null || st.trip() == null ? null : st.trip().headsign(),
                st == null || st.delayMin() == null ? null : Precision.TENTH.round(st.delayMin()), rtAgrees, r.lat(),
                r.lon());
    }


    private List<DiagJson.Silent> silent(List<Trip> trips, LiveTracking.State state, Map<String, VehicleView> latest,
                                         Instant lastPoll, Instant now) {
        Map<String, DiagJson.Silent> byBrigade = new java.util.TreeMap<>();
        for (Trip t : trips) {
            if (t.start().isAfter(now) || t.end().isBefore(now)) {
                continue;
            }
            String key = t.line() + "/" + Timetable.brigadeKey(t.brigade());
            VehicleView seen = latest.get(key);
            boolean reporting = seen != null && lastPoll != null && !seen.seenAt().isBefore(lastPoll);
            if (reporting || byBrigade.containsKey(key)) {
                continue;
            }
            byBrigade.put(key, new DiagJson.Silent(t.line(), t.brigade(), t.tripId(), t.headsign(), Times.hm(t.start()),
                    Times.hm(t.end()), seen == null ? null : seen.reading().vehicle(),
                    seen == null ? null : seen.seenAt().toString(),
                    seen == null ? null : Duration.between(seen.seenAt(), now).toSeconds()));
        }
        return List.copyOf(byBrigade.values());
    }

    private static String iso(Instant t) {
        return t == null ? null : t.toString();
    }

    private static Long age(Instant t, Instant now) {
        return t == null ? null : Duration.between(t, now).toSeconds();
    }
}
