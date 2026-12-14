package pl.kiedydojade.domain.model;

import java.time.Instant;

/** The trip GTFS-RT assigns to a vehicle; used only as a cross-check. */
public record RtVehicle(String tripId, Instant time) {}
