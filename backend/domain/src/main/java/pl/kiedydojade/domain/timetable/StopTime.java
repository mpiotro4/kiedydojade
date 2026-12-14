package pl.kiedydojade.domain.timetable;

import java.time.Instant;

/** One scheduled call of a trip at a stop. {@code alongM} is the position along the trip's shape. */
public record StopTime(int seq, String stopId, String name, double lat, double lon,
                       Instant arr, Instant dep, double alongM, boolean requestStop) {}
