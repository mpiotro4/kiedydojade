package pl.kiedydojade.adapter.web;

import java.time.Instant;
import org.springframework.stereotype.Service;
import pl.kiedydojade.domain.model.AgreementStats;
import pl.kiedydojade.domain.port.ObservationStore;

/** How often our trip matching agrees with the city's realtime feed. */
@Service
class AgreementService {
    private final ObservationStore store;

    AgreementService(ObservationStore store) {
        this.store = store;
    }

    /** {@code since}: {@code null} for all stored observations. */
    AgreementStats agreement(Instant since) {
        return store.agreement(since);
    }
}
