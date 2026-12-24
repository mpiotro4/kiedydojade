package pl.kiedydojade.adapter.db.heatmap;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SecondsTest {
    @Test
    void percentilesInterpolateAsPercentileContDoes() {
        var s = new Seconds();
        for (int v = 20; v >= 1; v--) {
            s.add((short) (v * 10));
        }
        assertThat(s.size()).isEqualTo(20);
        assertThat(s.percentile(0.5)).isEqualTo(105.0);
        assertThat(s.percentile(0.1)).isEqualTo(29.0);
        assertThat(s.percentile(0.9)).isEqualTo(181.0);
        s.add((short) 1000);    // added after a percentile was taken: sorted again
        assertThat(s.percentile(0.5)).isEqualTo(110.0);
    }
}
