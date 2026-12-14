package pl.kiedydojade.core.timetable;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.core.timetable.port.TimetableArchive;
import pl.kiedydojade.core.timetable.port.TimetableSource;
import pl.kiedydojade.support.TestData;

class TimetableAheadTest {
    // 2026-12-05 12:00 Warsaw; the test feed has trips of 134 on 2026-12-06
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-05T11:00:00Z"), ZoneOffset.UTC);

    record Saved(LocalDate day, int trips) {}

    static class Recorder implements TimetableArchive {
        final List<Saved> saved = new ArrayList<>();
        final List<Integer> shapesSeen = new ArrayList<>();

        @Override
        public void save(LocalDate serviceDate, Collection<Trip> trips, java.util.Map<String, pl.kiedydojade.domain.geo.Polyline> shapes) {
            saved.add(new Saved(serviceDate, trips.size()));
            shapesSeen.add(shapes.size());
        }
    }

    @Test
    void savesEachComingDayWithOnlyItsOwnTrips() {
        var archive = new Recorder();
        new TimetableAhead(new GtfsTimetableSource(TestData.gtfs(), List.of("134")), archive, CLOCK, 3).saveAhead();

        assertThat(archive.saved).extracting(Saved::day)
                .containsExactly(LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 8));
        assertThat(archive.shapesSeen.getFirst()).isPositive();   // the route shapes go along with the trips
        assertThat(archive.saved.getFirst().trips()).isEqualTo(76);   // none of 12-05's trips, today is not saved
    }

    @Test
    void aDayThatFailsDoesNotStopTheOthers() {
        var real = new GtfsTimetableSource(TestData.gtfs(), List.of("134"));
        TimetableSource flaky = day -> {
            if (day.equals(LocalDate.of(2026, 12, 7))) {
                throw new IllegalStateException("boom");
            }
            return real.forDay(day);
        };
        var archive = new Recorder();
        var outcome = new TimetableAhead(flaky, archive, CLOCK, 3).saveAhead();
        assertThat(outcome.failed()).containsOnlyKeys(LocalDate.of(2026, 12, 7));
        assertThat(archive.saved).extracting(Saved::day)
                .containsExactly(LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 8));
    }

    @Test
    void zeroDaysSavesNothing() {
        var archive = new Recorder();
        new TimetableAhead(new GtfsTimetableSource(TestData.gtfs(), List.of("134")), archive, CLOCK, 0).saveAhead();
        assertThat(archive.saved).isEmpty();
    }
}
