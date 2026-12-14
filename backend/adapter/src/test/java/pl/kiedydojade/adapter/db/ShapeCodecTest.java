package pl.kiedydojade.adapter.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.domain.model.Polyline;

class ShapeCodecTest {
    @Test
    void aShapeSurvivesTheRoundTripToJson() {
        var shape = new Polyline(List.of(new double[] {52.1, 21.0}, new double[] {52.1, 21.001}, new double[] {52.101, 21.001}),
                new double[] {0, 68.5, 179.6});
        String json = ShapeCodec.encode(shape);
        assertThat(json).isEqualTo("[[52.100000,21.000000,0.0],[52.100000,21.001000,68.5],[52.101000,21.001000,179.6]]");

        var back = ShapeCodec.decode(json);
        assertThat(back.alongM()).containsExactly(0, 68.5, 179.6);
        double[] mid = back.latLonAt(68.5);
        assertThat(mid[0]).isCloseTo(52.1, within(1e-6));
        assertThat(mid[1]).isCloseTo(21.001, within(1e-6));
    }

    @Test
    void unreadableJsonIsAnIllegalArgument() {
        assertThatThrownBy(() -> ShapeCodec.decode("not json")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShapeCodec.decode("[[52.1,21.0]]")).isInstanceOf(IllegalArgumentException.class);
    }
}
