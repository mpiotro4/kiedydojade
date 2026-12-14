package pl.kiedydojade.app.config;

import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.core.timetable.port.TimetableArchive;
import pl.kiedydojade.core.timetable.port.TimetableSource;

/**
 * Every time a day's timetable is loaded, its trips are also saved, so history can be read against the
 * timetable that applied that day. A failed save is logged and never stops the app from using the timetable.
 */
final class ArchivingTimetableSource implements TimetableSource {
    private static final Logger log = LoggerFactory.getLogger(ArchivingTimetableSource.class);

    private final TimetableSource source;
    private final TimetableArchive archive;

    ArchivingTimetableSource(TimetableSource source, TimetableArchive archive) {
        this.source = source;
        this.archive = archive;
    }

    @Override
    public Timetable forDay(LocalDate day) {
        log.info("Loading the timetable of {}", day);
        Timetable tt = source.forDay(day);
        try {   // the timetable also holds yesterday's trips that run past midnight; those were saved yesterday
            var own = tt.trips().stream().filter(t -> t.serviceDate().equals(day)).toList();
            long t0 = System.nanoTime();
            archive.save(day, own, tt.shapes());
            log.info("Timetable of {} in use: {} trips (saved to the database in {} ms)", day, own.size(),
                    (System.nanoTime() - t0) / 1_000_000);
        } catch (RuntimeException e) {
            log.error("Could not save the timetable of {}", day, e);
        }
        return tt;
    }
}
