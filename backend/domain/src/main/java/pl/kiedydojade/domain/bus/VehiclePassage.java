package pl.kiedydojade.domain.bus;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One stop a vehicle passed on a service day, with the trip it was on, for the vehicle's day chart.
 * {@code predicted}, {@code p10} and {@code p90}: the forecast for that stop made closest to 15 minutes before the
 * bus came (as the trip panel shows it); all null when none was kept, the range null when the model gave none.
 */
public record VehiclePassage(LocalDate serviceDate, String tripId, String line, String headsign, String brigade,
                             int seq, String stopName, Instant scheduled, Instant actual, double delayMin,
                             Instant predicted, Instant p10, Instant p90) {}
