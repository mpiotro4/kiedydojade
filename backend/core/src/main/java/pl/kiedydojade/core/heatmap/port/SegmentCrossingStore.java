package pl.kiedydojade.core.heatmap.port;

import java.time.LocalDate;

/** The stored crossings the heatmap reads, filled from the measurements. */
public interface SegmentCrossingStore {
    /**
     * Builds the days that are missing or were not over when last built: today, yesterday and, on the first run,
     * the whole history. Returns how many days were built.
     */
    int refresh(LocalDate today);
}
