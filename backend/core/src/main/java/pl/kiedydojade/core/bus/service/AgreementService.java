package pl.kiedydojade.core.bus.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;
import pl.kiedydojade.domain.bus.AgreementStats;
import pl.kiedydojade.core.bus.port.ObservationStore;

/** How often our trip matching agrees with the city's realtime feed. */
@Service
public class AgreementService {
    /**
     * Without a chosen start the counts cover this much: over every stored position they are several full scans of
     * a table that only grows, too slow for a public page (and longer than a page query may run).
     */
    static final Duration DEFAULT_SPAN = Duration.ofDays(7);

    private final ObservationStore store;
    private final Clock clock;

    public AgreementService(ObservationStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    /** {@code since}: {@code null} for the last {@link #DEFAULT_SPAN}. */
    public AgreementStats agreement(Instant since) {
        return store.agreement(since != null ? since : clock.instant().minus(DEFAULT_SPAN));
    }
}
