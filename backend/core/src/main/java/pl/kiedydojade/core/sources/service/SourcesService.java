package pl.kiedydojade.core.sources.service;

import java.time.Instant;
import org.springframework.stereotype.Service;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.core.sources.port.TimetableFeed;

/**
 * When the data shown was made and when it was fetched: the city's terms of re-use ask for both next to the name
 * of the source.
 */
@Service
public class SourcesService {
    /** ISO instants and the feed's own stamp; each null when unknown. */
    public record Sources(String positionsFetchedAt, String timetableMadeAt, String timetableFetchedAt) {}

    private final LiveTracking tracking;
    private final TimetableFeed feed;

    public SourcesService(LiveTracking tracking, TimetableFeed feed) {
        this.tracking = tracking;
        this.feed = feed;
    }

    public Sources sources() {
        var version = feed.version();
        return new Sources(iso(tracking.health().lastSuccess()),
                version.map(TimetableFeed.Version::madeAt).orElse(null),
                version.map(v -> iso(v.fetchedAt())).orElse(null));
    }

    private static String iso(Instant t) {
        return t == null ? null : t.toString();
    }
}
