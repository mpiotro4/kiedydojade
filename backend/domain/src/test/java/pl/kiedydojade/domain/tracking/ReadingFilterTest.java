package pl.kiedydojade.domain.tracking;

import static org.assertj.core.api.Assertions.assertThat;
import static pl.kiedydojade.domain.tracking.Fixtures.at;

import org.junit.jupiter.api.Test;
import pl.kiedydojade.domain.model.FilterSettings;
import pl.kiedydojade.domain.model.FilterVerdict;
import pl.kiedydojade.domain.model.Reading;

class ReadingFilterTest {
    private static Reading r(double sec, double lat, double lon) {
        return new Reading("1", "134", "1", at(sec), lat, lon);
    }

    private static Reading r(double sec) {
        return r(sec, 52.27, 20.97);
    }

    @Test
    void duplicateAndStale() {
        var f = new ReadingFilter(FilterSettings.defaults());
        assertThat(f.check(r(0), at(5))).isEqualTo(FilterVerdict.OK);
        assertThat(f.check(r(0), at(20))).isEqualTo(FilterVerdict.DUPLICATE);
        assertThat(f.check(r(15), at(15 + 301))).isEqualTo(FilterVerdict.STALE);
    }

    @Test
    void gpsJumpRejectedThenRecovers() {
        var f = new ReadingFilter(new FilterSettings(300, 80, 3));
        assertThat(f.check(r(0), at(2))).isEqualTo(FilterVerdict.OK);
        // 9 km in 36 s (the real glitch seen on bus 1918)
        assertThat(f.check(r(36, 52.3367, 21.0468), at(38))).isEqualTo(FilterVerdict.GPS_JUMP);
        assertThat(f.check(r(72, 52.27005, 20.97), at(74))).isEqualTo(FilterVerdict.OK);   // back to normal
        // a vehicle that really moved (our last point was the bad one): accepted on the 3rd try
        assertThat(f.check(r(100, 52.40, 20.97), at(102))).isEqualTo(FilterVerdict.GPS_JUMP);
        assertThat(f.check(r(130, 52.40, 20.97), at(132))).isEqualTo(FilterVerdict.GPS_JUMP);
        assertThat(f.check(r(160, 52.40, 20.97), at(162))).isEqualTo(FilterVerdict.OK);
    }
}
