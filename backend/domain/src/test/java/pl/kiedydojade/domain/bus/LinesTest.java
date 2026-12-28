package pl.kiedydojade.domain.bus;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import pl.kiedydojade.domain.timetable.Timetable;

class LinesTest {
    @Test
    void tramsAreTheLinesBelow100() {
        assertThat(java.util.List.of("1", "9", "17", "76")).allMatch(Lines::isTram);
        assertThat(java.util.List.of("134", "520", "N01", "L-1", "E-2", "C40", "ŚW")).noneMatch(Lines::isTram);
    }

    @Test
    void leadingZerosDoNotTellBrigadesApart() {
        assertThat(Timetable.brigadeKey("012")).isEqualTo(Timetable.brigadeKey("12")).isEqualTo("12");
        assertThat(Timetable.brigadeKey("0")).isEqualTo("0");
    }
}
