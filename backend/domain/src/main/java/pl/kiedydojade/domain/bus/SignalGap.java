package pl.kiedydojade.domain.bus;

import java.time.Instant;

/** A time on a trip with no readings from the bus: from the last one before it to the first one after it. */
public record SignalGap(Instant from, Instant to) {}
