package pl.kiedydojade.domain.parking;

import java.time.Instant;

/** A stored reading of free spaces. */
public record ParkingSample(Instant at, int free) {}
