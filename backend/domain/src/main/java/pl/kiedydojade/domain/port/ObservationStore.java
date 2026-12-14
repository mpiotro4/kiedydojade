package pl.kiedydojade.domain.port;

import java.time.Instant;
import java.util.List;
import pl.kiedydojade.domain.model.AgreementStats;
import pl.kiedydojade.domain.model.Observation;

public interface ObservationStore {
    /** Stores observations; ones already stored (same vehicle and GPS time) are ignored. */
    void save(List<Observation> observations);

    /** How often our trip match equals the GTFS-RT trip, over positions that passed the filter (since: optional). */
    AgreementStats agreement(Instant since);
}
