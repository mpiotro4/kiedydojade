package pl.kiedydojade.domain.timetable;

import java.time.Instant;

/**
 * A trip that takes a rider from one stop to another without changing: where it boards ({@code fromSeq}, the
 * scheduled departure) and where it gets off ({@code toSeq}, the scheduled arrival). Stop names carry the pole
 * code ("Żerań FSO 03").
 */
public record Ride(String tripId, String line, String brigade, String headsign, String directionId, int fromSeq,
                   String fromStop, Instant fromScheduled, int toSeq, String toStop, Instant toScheduled) {}
