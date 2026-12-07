package pl.kiedydojade.domain.model;

import java.time.Instant;

/**
 * A bus at some chosen moment: recorded (from stored positions) or planned (where the timetable puts it).
 * {@code vehicle}, {@code delayMin} and the last-stop fields are null for a planned bus or an unmatched one.
 */
public record FleetBus(String line, String brigade, String vehicle, double lat, double lon, Instant time,
                       String tripId, String headsign, String directionId, String status, Double delayMin,
                       String lastStop, Instant lastStopScheduled, Instant lastStopActual) {}
