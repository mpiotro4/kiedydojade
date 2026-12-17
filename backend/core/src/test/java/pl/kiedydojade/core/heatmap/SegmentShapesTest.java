package pl.kiedydojade.core.heatmap;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.heatmap.SegmentShape;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.timetable.Trip;

class SegmentShapesTest {
    static final Instant T0 = Instant.parse("2026-12-07T07:00:00Z");
    static final LocalDate DAY = LocalDate.of(2026, 12, 7);

    /** A straight shape north along 21.0 E, one point every 100 m (about 0.0009 degrees of latitude). */
    static Polyline shape(int points) {
        List<double[]> ll = new ArrayList<>();
        double[] along = new double[points];
        for (int i = 0; i < points; i++) {
            ll.add(new double[] {52.0 + i * 0.000899, 21.0});
            along[i] = i * 100.0;
        }
        return new Polyline(ll, along);
    }

    static StopTime stop(int seq, String id, double alongM) {
        return new StopTime(seq, id, "Stop " + id, 52.0 + alongM / 100 * 0.000899, 21.0, T0, T0, alongM, false);
    }

    static Trip trip(String id, String line, String shapeId, StopTime... stops) {
        return new Trip(id, line, DAY, DAY + ":PcS", "1", "0", "X", "V", shapeId, List.of(stops));
    }

    @Test
    void eachPairOfConsecutiveStopsIsOneSegmentWithAllItsLines() {
        var tt = new Timetable(List.of(
                trip("t1", "134", "S", stop(1, "a", 0), stop(2, "b", 250), stop(3, "c", 600)),
                trip("t2", "326", "S", stop(1, "a", 0), stop(2, "b", 250)),
                trip("t3", "134", "S", stop(1, "a", 0), stop(2, "b", 250))), Map.of("S", shape(8)));

        List<SegmentShape> segments = SegmentShapes.of(tt);

        assertThat(segments).extracting(s -> s.fromStop() + ">" + s.toStop()).containsExactly("a>b", "b>c");
        assertThat(segments.getFirst().lines()).containsExactly("134", "326");
        assertThat(segments.getFirst().fromName()).isEqualTo("Stop a");
    }

    @Test
    void theSegmentIsCutOutOfTheShapeBetweenItsStops() {
        var tt = new Timetable(List.of(trip("t1", "134", "S", stop(1, "a", 250), stop(2, "b", 520))),
                Map.of("S", shape(8)));

        List<double[]> points = SegmentShapes.of(tt).getFirst().points();

        // the stop at 250 m, the shape's points at 300, 400 and 500 m, the stop at 520 m
        assertThat(points).hasSize(5);
        assertThat(points.getFirst()[0]).isCloseTo(52.0 + 2.5 * 0.000899, org.assertj.core.data.Offset.offset(1e-5));
        assertThat(points.get(1)[0]).isCloseTo(52.0 + 3 * 0.000899, org.assertj.core.data.Offset.offset(1e-5));
        assertThat(points.getLast()[0]).isCloseTo(52.0 + 5.2 * 0.000899, org.assertj.core.data.Offset.offset(1e-5));
    }

    @Test
    void withoutAShapeTheSegmentIsAStraightLineBetweenTheStops() {
        var tt = new Timetable(List.of(trip("t1", "134", "missing", stop(1, "a", 0), stop(2, "b", 300))), Map.of());

        List<double[]> points = SegmentShapes.of(tt).getFirst().points();

        assertThat(points).hasSize(2);
        assertThat(points.getFirst()).containsExactly(52.0, 21.0);
    }

    @Test
    void theCutMostTripsUseIsDrawn() {
        var tt = new Timetable(List.of(
                trip("t1", "134", "S", stop(1, "a", 0), stop(2, "b", 300)),
                trip("t2", "326", "T", stop(1, "a", 0), stop(2, "b", 300)),
                trip("t3", "326", "T", stop(1, "a", 0), stop(2, "b", 300))),
                Map.of("S", shape(8), "T", new Polyline(List.of(new double[] {52.0, 21.0}, new double[] {52.0036, 21.0}),
                        new double[] {0, 400})));

        // shape T has no point between the stops, S has two: T is drawn, by two trips against one
        assertThat(SegmentShapes.of(tt).getFirst().points()).hasSize(2);
    }
}
