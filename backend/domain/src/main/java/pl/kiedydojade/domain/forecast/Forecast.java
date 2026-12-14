package pl.kiedydojade.domain.forecast;

import java.time.Instant;

/** A predicted time of passing a stop: the best guess, an 80% range (p10 to p90) and the model that made it. */
public record Forecast(Instant at, Instant p10, Instant p90, String model) {}
