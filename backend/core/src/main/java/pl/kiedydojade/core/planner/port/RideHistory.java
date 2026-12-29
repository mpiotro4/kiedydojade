package pl.kiedydojade.core.planner.port;

import java.time.Instant;
import java.util.List;

/** How late the vehicles of earlier days were, for "how is it usually?" next to a planned ride. */
public interface RideHistory {
    /**
     * The measured delays (minutes, negative: early) at the stop of the line's trips that were due there at one of the
     * {@code scheduled} moments; a moment nothing was measured for adds nothing.
     */
    List<Double> delays(String line, String directionId, String stopId, List<Instant> scheduled);
}
