package pl.kiedydojade.adapter.gtfs;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class GtfsTimeTest {
    private static Instant gtfsTime(LocalDate day, String hms) {
        return GtfsTimetableSource.serviceDayOrigin(day).plusSeconds(GtfsTimetableSource.gtfsSeconds(hms));
    }

    @Test
    void gtfsTimeOnDstDays() {
        // 2027-03-28: clocks go 02:00 -> 03:00. Per the GTFS spec times count from "noon minus 12h", i.e.
        // 10:00 UTC - 12h = 22:00 UTC the day before, so on this day they are 1 h off wall-clock time before
        // 02:00 and exact afterwards.
        assertThat(gtfsTime(LocalDate.of(2027, 3, 28), "01:00:00")).isEqualTo(Instant.parse("2027-03-27T23:00:00Z"));
        assertThat(gtfsTime(LocalDate.of(2027, 3, 28), "12:00:00")).isEqualTo(Instant.parse("2027-03-28T10:00:00Z"));
        // after midnight on the same service day
        assertThat(gtfsTime(LocalDate.of(2026, 12, 6), "25:30:00")).isEqualTo(Instant.parse("2026-12-07T00:30:00Z"));
    }
}
