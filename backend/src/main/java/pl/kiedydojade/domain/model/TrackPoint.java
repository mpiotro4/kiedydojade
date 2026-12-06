package pl.kiedydojade.domain.model;

import java.time.Instant;

/** A reading projected onto the current trip's shape. */
public record TrackPoint(Instant t, double along, double dist) {}
