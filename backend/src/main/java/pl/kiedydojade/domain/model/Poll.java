package pl.kiedydojade.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** One round of fetched data. {@code time} is when it was fetched (for recordings: the newest GPS time). */
public record Poll(List<Reading> readings, Map<String, RtVehicle> rt, Instant time) {}
