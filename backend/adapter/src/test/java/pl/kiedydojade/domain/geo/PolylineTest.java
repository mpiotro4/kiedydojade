package pl.kiedydojade.domain.geo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class PolylineTest {
    @Test
    void simplifyingDropsOnlyThePointsTheLineDoesNotNeed() {
        // due north, one point 1 m off the straight line, then a real corner to the east
        Polyline shape = new Polyline(List.of(
                new double[] {52.2000, 21.00000},
                new double[] {52.2010, 21.000015},
                new double[] {52.2020, 21.00000},
                new double[] {52.2020, 21.00200}), new double[] {0, 111, 222, 359});

        List<double[]> simplified = shape.simplifiedLatLons(3);

        assertThat(simplified).hasSize(3);
        assertThat(simplified.get(1)[0]).isCloseTo(52.2020, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(shape.simplifiedLatLons(0.5)).hasSize(4);
    }
}
