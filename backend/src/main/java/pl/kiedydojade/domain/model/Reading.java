package pl.kiedydojade.domain.model;

import java.time.Instant;

/** One GPS position from the city API. */
public record Reading(String vehicle, String line, String brigade, Instant time, double lat, double lon) {}
