package pl.kiedydojade.core.forecast;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.domain.timetable.TripSchedule;

class NoForecasterTest {
    @Test
    void predictsNothingAndSaysSo() {
        var trip = new TripSchedule("t1", "134", "Olesin", "0", "004", List.of());
        var f = new NoForecaster();
        assertThat(f.forecast(trip, 1, Instant.parse("2026-12-06T11:00:00Z"))).isEmpty();
        assertThat(f.version()).isEqualTo("none");
    }
}
