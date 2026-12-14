package pl.kiedydojade.app.config;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.core.bus.port.BackfillStore;
import pl.kiedydojade.core.timetable.port.TimetableSource;
import pl.kiedydojade.core.bus.tracking.Backfill;

/** Goes through the requested days: match again, report, and write only with {@code apply}. */
final class BackfillRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(BackfillRunner.class);

    private final TimetableSource timetables;
    private final BackfillStore store;
    private final Backfill backfill;
    private final LocalDate from, to;
    private final boolean apply;
    private final Clock clock;

    BackfillRunner(TimetableSource timetables, BackfillStore store, Backfill backfill, LocalDate from, LocalDate to,
                   boolean apply) {
        this(timetables, store, backfill, from, to, apply, Clock.systemUTC());
    }

    BackfillRunner(TimetableSource timetables, BackfillStore store, Backfill backfill, LocalDate from, LocalDate to,
                   boolean apply, Clock clock) {
        this.timetables = timetables;
        this.store = store;
        this.backfill = backfill;
        this.from = from;
        this.to = to;
        this.apply = apply;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        LocalDate today = Times.local(clock.instant()).toLocalDate();
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("kiedy.backfill.to is before kiedy.backfill.day");
        }
        if (apply && !to.isBefore(today)) {
            throw new IllegalArgumentException("Writing is only allowed for finished days (before " + today
                    + "): the running app is still writing today's rows. Run without apply to see the report.");
        }
        log.info("Backfill {} .. {}: {}", from, to, apply ? "WRITING changes" : "report only (add --kiedy.backfill.apply=true to write)");
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            day(d);
        }
    }

    private void day(LocalDate d) {
        var timetable = timetables.forDay(d);
        if (timetable.trips().stream().noneMatch(t -> t.serviceDate().equals(d))) {
            log.warn("{}: no timetable of this day, neither saved in the database nor in the feed on disk: skipped", d);
            return;
        }
        Instant start = d.atStartOfDay(Times.LOCAL).toInstant();
        Instant end = d.plusDays(1).atStartOfDay(Times.LOCAL).toInstant();
        var positions = store.positions(start, end);
        var result = backfill.replay(positions, timetable);
        Map<String, Long> perVehicle = result.rematched().stream().map(o -> o.reading().vehicle())
                .collect(Collectors.groupingBy(v -> v, TreeMap::new, Collectors.counting()));
        int passages = result.rematched().stream().mapToInt(o -> o.passages().size()).sum()
                + result.withPassages().stream().mapToInt(o -> o.passages().size()).sum();
        log.info("{}: {} readings, {} had no trip, {} would get one now, {} still without; stop passages found: {} (stops already measured stay); GTFS-RT names the same trip for {} of {} new matches that have one; by vehicle: {}",
                d, result.replayed(), result.wereUnmatched(), result.rematched().size(), result.stillUnmatched(),
                passages, result.rtAgree(), result.rtCompared(), perVehicle);
        if (apply) {
            int changed = store.apply(result.rematched(), result.withPassages());
            log.info("{}: written, {} position rows changed", d, changed);
        }
    }
}
