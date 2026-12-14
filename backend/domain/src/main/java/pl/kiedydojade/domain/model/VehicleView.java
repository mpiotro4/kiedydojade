package pl.kiedydojade.domain.model;

import java.time.Instant;

/** Latest known state of one vehicle, for the page. */
public record VehicleView(Reading reading, Status status, RtVehicle rt, Instant seenAt) {}
