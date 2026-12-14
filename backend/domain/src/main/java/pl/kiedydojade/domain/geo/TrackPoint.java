package pl.kiedydojade.domain.geo;

import java.time.Instant;

/** A reading projected onto the current trip's shape. */
public record TrackPoint(Instant t, double along, double dist) {}
