package pl.kiedydojade.core.bus.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import pl.kiedydojade.domain.bus.FleetBus;
import pl.kiedydojade.domain.timetable.TripSchedule;

/** Where the buses were (or should have been) at a given moment, from what was stored. */
public interface FleetHistory {
    /** Each vehicle's last stored position at or before {@code at} (not older than a couple of minutes). */
    List<FleetBus> recordedAt(Instant at);

    /** The buses the stored timetable has on the road at {@code at}, placed between their stops by time. */
    List<FleetBus> scheduledAt(Instant at);

    /** The stops of a stored trip with the passages measured up to {@code at}; empty if the trip is not stored. */
    Optional<TripSchedule> tripAt(String tripId, Instant at);
}
