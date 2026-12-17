package pl.kiedydojade.domain.heatmap;

import java.time.LocalDate;

/**
 * Which crossings the heatmap pools: the service days {@code from} (inclusive) to {@code to} (exclusive), one day
 * group ("weekday", "saturday", "sunday"; null: every day), the half hours {@code slotFrom} (inclusive) to
 * {@code slotTo} (exclusive) of the local day (0 to 48), and one line (null: every collected line).
 */
public record HeatFilter(LocalDate from, LocalDate to, String dayGroup, int slotFrom, int slotTo, String line) {
    public HeatFilter {
        if (!from.isBefore(to)) {
            throw new IllegalArgumentException("from must be before to");
        }
        if (slotFrom < 0 || slotTo > 48 || slotFrom >= slotTo) {
            throw new IllegalArgumentException("slots must be 0 <= from < to <= 48");
        }
    }
}
