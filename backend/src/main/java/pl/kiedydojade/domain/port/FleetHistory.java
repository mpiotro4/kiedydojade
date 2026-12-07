package pl.kiedydojade.domain.port;

import java.time.Instant;
import java.util.List;
import pl.kiedydojade.domain.model.FleetBus;

/** Where the buses were (or should have been) at a given moment, from what was stored. */
public interface FleetHistory {
    /** Each vehicle's last stored position at or before {@code at} (not older than a couple of minutes). */
    List<FleetBus> recordedAt(Instant at);

    /** The buses the stored timetable has on the road at {@code at}, placed between their stops by time. */
    List<FleetBus> scheduledAt(Instant at);
}
