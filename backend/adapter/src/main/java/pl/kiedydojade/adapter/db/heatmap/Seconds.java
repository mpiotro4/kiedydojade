package pl.kiedydojade.adapter.db.heatmap;

import java.util.Arrays;

/** A growing list of durations in whole seconds, two bytes each, and its percentiles. */
final class Seconds {
    private short[] values = new short[8];
    private int size;
    private boolean sorted = true;

    void add(short v) {
        if (size == values.length) {
            values = Arrays.copyOf(values, size + (size >> 1));
        }
        values[size++] = v;
        sorted = false;
    }

    int size() {
        return size;
    }

    /** As PostgreSQL's {@code percentile_cont}: interpolated between the two nearest values. Not for an empty list. */
    double percentile(double p) {
        if (!sorted) {
            Arrays.sort(values, 0, size);
            sorted = true;
        }
        double at = p * (size - 1);
        int low = (int) Math.floor(at);
        int high = (int) Math.ceil(at);
        return values[low] + (at - low) * (values[high] - values[low]);
    }
}
