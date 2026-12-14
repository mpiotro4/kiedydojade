package pl.kiedydojade.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class PolylineTest {
    @Test
    void bearingFollowsTheLine() {
        double[] o = Geo.toXy(52.25, 20.95);
        Polyline eastThenNorth = new Polyline(List.of(Geo.toLatLon(o[0], o[1]), Geo.toLatLon(o[0] + 100, o[1]),
                Geo.toLatLon(o[0] + 100, o[1] + 100)), new double[] {0, 100, 200});
        assertThat(Math.round(eastThenNorth.bearingAt(50))).isEqualTo(90);
        assertThat(Math.round(eastThenNorth.bearingAt(150))).isEqualTo(0);
    }

    @Test
    void latLonAtFollowsTheLineAndIsClampedToIt() {
        double[] o = Geo.toXy(52.25, 20.95);
        Polyline p = new Polyline(List.of(Geo.toLatLon(o[0], o[1]), Geo.toLatLon(o[0] + 100, o[1]),
                Geo.toLatLon(o[0] + 100, o[1] + 100)), new double[] {0, 100, 200});
        double[] at150 = p.latLonAt(150);
        double[] expected = Geo.toLatLon(o[0] + 100, o[1] + 50);
        assertThat(at150[0]).isCloseTo(expected[0], org.assertj.core.api.Assertions.within(1e-9));
        assertThat(at150[1]).isCloseTo(expected[1], org.assertj.core.api.Assertions.within(1e-9));
        assertThat(p.latLonAt(-50)).containsExactly(p.latLonAt(0));
        assertThat(p.latLonAt(999)).containsExactly(p.latLonAt(200));
        assertThat(p.alongM()).containsExactly(0, 100, 200);
    }

    @Test
    void projectionCanBeLimitedToARangeAlongTheLine() {
        // a U-shaped line: the point is closest to the far arm, but limiting the search keeps it on the near one
        double[] o = Geo.toXy(52.25, 20.95);
        Polyline u = new Polyline(List.of(Geo.toLatLon(o[0], o[1]), Geo.toLatLon(o[0] + 1000, o[1]),
                Geo.toLatLon(o[0] + 1000, o[1] + 20), Geo.toLatLon(o[0], o[1] + 20)), new double[] {0, 1000, 1020, 2020});
        double[] p = Geo.toLatLon(o[0] + 500, o[1] + 15);
        assertThat(u.project(p[0], p[1]).alongM()).isBetween(1500.0, 1520.0);
        assertThat(u.project(p[0], p[1], 0, 1000).alongM()).isBetween(490.0, 510.0);
    }
}
