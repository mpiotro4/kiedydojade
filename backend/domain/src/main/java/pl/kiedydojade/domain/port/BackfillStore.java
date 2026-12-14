package pl.kiedydojade.domain.port;

import java.time.Instant;
import java.util.List;
import pl.kiedydojade.domain.model.Observation;
import pl.kiedydojade.domain.model.StoredPosition;

/** Stored positions to match again, and where the better matches go. */
public interface BackfillStore {
    /** Readings that passed the filter in [from, to), oldest first. */
    List<StoredPosition> positions(Instant from, Instant to);

    /**
     * Writes the new matches of rows that had none (a row that has a trip is never changed), and the stop
     * passages found on the way (a stop already measured keeps its measurement). All or nothing.
     *
     * @return how many position rows were changed
     */
    int apply(List<Observation> rematched, List<Observation> withPassages);
}
