package pl.kiedydojade.core.timetable;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.core.timetable.port.TimetableArchive;
import pl.kiedydojade.core.timetable.port.TimetableSource;

/**
 * Saves the timetable of the coming days, so the time selector can show a plan for tomorrow and later. Each run
 * replaces what was saved for those days, so a change in the feed shows up; once a day has arrived, the saved
 * copy of it stops being replaced by anything but the app's own load of that day.
 */
public final class TimetableAhead {
    private final TimetableSource timetables;
    private final TimetableArchive archive;
    private final Clock clock;
    private final int days;

    public TimetableAhead(TimetableSource timetables, TimetableArchive archive, Clock clock, int days) {
        this.timetables = timetables;
        this.archive = archive;
        this.clock = clock;
        this.days = days;
    }

    /** Which days were saved and which failed (and why); a failing day never stops the others. */
    public record Outcome(List<LocalDate> saved, Map<LocalDate, RuntimeException> failed) {}

    /** Tomorrow and the following days up to the configured number. */
    public Outcome saveAhead() {
        List<LocalDate> saved = new ArrayList<>();
        Map<LocalDate, RuntimeException> failed = new LinkedHashMap<>();
        LocalDate today = Times.local(clock.instant()).toLocalDate();
        for (int i = 1; i <= days; i++) {
            LocalDate day = today.plusDays(i);
            try {   // the timetable also holds the previous day's trips running past midnight: those belong to that day
                var tt = timetables.forDay(day);
                var trips = tt.trips().stream().filter(t -> t.serviceDate().equals(day)).toList();
                archive.save(day, trips, tt.shapes());
                saved.add(day);
            } catch (RuntimeException e) {
                failed.put(day, e);
            }
        }
        return new Outcome(saved, failed);
    }
}
