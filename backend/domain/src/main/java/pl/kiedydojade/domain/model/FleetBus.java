package pl.kiedydojade.domain.model;

import java.time.Instant;

/**
 * A bus at some chosen moment: recorded (from stored positions) or planned (where the timetable puts it).
 * {@code vehicle}, {@code delayMin} and the last-stop fields are null for a planned bus or an unmatched one.
 * {@code bearing}: degrees clockwise from north, only for a planned bus (null otherwise).
 */
public record FleetBus(String line, String brigade, String vehicle, double lat, double lon, Instant time,
                       String tripId, String headsign, String directionId, String status, Double delayMin,
                       String lastStop, Instant lastStopScheduled, Instant lastStopActual, Long bearing) {
    /** Without a direction of travel (recorded buses: only a planned bus has one, from the route). */
    public FleetBus(String line, String brigade, String vehicle, double lat, double lon, Instant time, String tripId,
                    String headsign, String directionId, String status, Double delayMin, String lastStop,
                    Instant lastStopScheduled, Instant lastStopActual) {
        this(line, brigade, vehicle, lat, lon, time, tripId, headsign, directionId, status, delayMin, lastStop,
                lastStopScheduled, lastStopActual, null);
    }
}
