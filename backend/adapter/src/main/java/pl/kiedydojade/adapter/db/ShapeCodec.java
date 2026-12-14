package pl.kiedydojade.adapter.db;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import pl.kiedydojade.domain.geo.Polyline;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** A route shape as the JSON kept in {@code timetable_shapes.points}: {@code [[lat, lon, along_m], ...]}. */
public final class ShapeCodec {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ShapeCodec() {}

    public static String encode(Polyline shape) {
        List<double[]> pts = shape.latLons();
        double[] along = shape.alongM();
        StringBuilder sb = new StringBuilder(pts.size() * 36).append('[');
        for (int i = 0; i < pts.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(String.format(Locale.ROOT, "[%.6f,%.6f,%.1f]", pts.get(i)[0], pts.get(i)[1], along[i]));
        }
        return sb.append(']').toString();
    }

    public static Polyline decode(String json) {
        try {
            double[][] a = JSON.readValue(json, double[][].class);
            List<double[]> latLons = new ArrayList<>(a.length);
            double[] along = new double[a.length];
            for (int i = 0; i < a.length; i++) {
                latLons.add(new double[] {a[i][0], a[i][1]});
                along[i] = a[i][2];
            }
            return new Polyline(latLons, along);
        } catch (JacksonException | IndexOutOfBoundsException e) {
            throw new IllegalArgumentException("unreadable shape: " + e.getMessage(), e);
        }
    }
}
