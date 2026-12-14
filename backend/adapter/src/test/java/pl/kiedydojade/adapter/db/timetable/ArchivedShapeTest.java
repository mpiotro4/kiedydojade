package pl.kiedydojade.adapter.db.timetable;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.domain.timetable.StopTime;

class ArchivedShapeTest {
    private static StopTime stop(int seq, double lon, double along) {
        Instant t = Instant.parse("2026-12-06T11:00:00Z");
        return new StopTime(seq, "s" + seq, "S" + seq, 52.25, lon, t, t, along, false);
    }

    @Test
    void aLineThroughTheStopsKeepsTheTimetableScaleAndSkipsRepeatedPlaces() {
        var line = JdbcArchivedTimetable.throughStops(List.of(stop(0, 20.95, 0), stop(1, 20.95, 0),
                stop(2, 20.96, 700), stop(3, 20.97, 1400)));

        assertThat(line.lengthM()).isEqualTo(1400);
        var p = line.project(52.25, 20.965);
        assertThat(p.alongM()).isBetween(1000.0, 1100.0);
        assertThat(p.distM()).isLessThan(5);
    }

    @Test
    void fewerThanTwoPlacesGiveNoLine() {
        assertThat(JdbcArchivedTimetable.throughStops(List.of(stop(0, 20.95, 0), stop(1, 20.96, 0)))).isNull();
    }
}
