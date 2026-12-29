package pl.kiedydojade.core.bus.port;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import pl.kiedydojade.domain.bus.FleetBus;
import pl.kiedydojade.domain.bus.VehiclePassage;
import pl.kiedydojade.domain.timetable.TripSchedule;

/** Where the buses were (or should have been) at a given moment, from what was stored. */
public interface FleetHistory {
    /** Each vehicle's last stored position at or before {@code at} (not older than a couple of minutes). */
    List<FleetBus> recordedAt(Instant at);

    /** The buses the stored timetable has on the road at {@code at}, placed between their stops by time. */
    List<FleetBus> scheduledAt(Instant at);

    /**
     * {@link #recordedAt} for several moments, one list per moment in the order given. An implementation should
     * answer them together (playback asks for dozens of moments at once); this default asks one by one.
     */
    default List<List<FleetBus>> recordedAt(List<Instant> moments) {
        return moments.stream().map(m -> recordedAt(m)).toList();
    }

    /** {@link #scheduledAt} for several moments, one list per moment in the order given; see {@link #recordedAt(List)}. */
    default List<List<FleetBus>> scheduledAt(List<Instant> moments) {
        return moments.stream().map(m -> scheduledAt(m)).toList();
    }

    /** The stops of a stored trip with the passages measured up to {@code at}; empty if the trip is not stored. */
    Optional<TripSchedule> tripAt(String tripId, Instant at);

    /**
     * Every stop the vehicle was measured passing on the service day {@code day}, over all its trips, in the order
     * it passed them; empty when it did not run that day.
     */
    List<VehiclePassage> vehicleDay(String vehicle, LocalDate day);

    /** A passage with the vehicle that made it: what a whole line's day is made of. */
    record LinePassage(String vehicle, VehiclePassage passage) {}

    /**
     * The passages of all the line's vehicles on the service day {@code day}, by brigade and vehicle and then in the
     * order they were made. Without forecasts: the line's overview does not draw them.
     */
    List<LinePassage> lineDay(String line, LocalDate day);

    /**
     * The runs measured on the service day {@code day}: one per line, brigade and vehicle, with when the vehicle was
     * first and last measured on it; by line, then first passage.
     */
    List<DayRun> vehiclesOn(LocalDate day);

    record DayRun(String line, String brigade, String vehicle, Instant first, Instant last) {}
}
