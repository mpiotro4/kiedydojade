package pl.kiedydojade.domain.forecast;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A forecast the system issued, as the {@code forecasts} table keeps it: made at {@code issuedAt} (from data known
 * then) for the bus on trip {@code tripId} of {@code serviceDate} to pass the stop with GTFS sequence {@code seq}.
 * {@code p10} and {@code p90} are null for a model without a range.
 */
public record IssuedForecast(Instant issuedAt, LocalDate serviceDate, String tripId, int seq, String model,
                             Instant predicted, Instant p10, Instant p90) {}
