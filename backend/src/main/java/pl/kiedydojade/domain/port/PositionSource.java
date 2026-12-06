package pl.kiedydojade.domain.port;

import pl.kiedydojade.domain.model.Poll;

/** Where vehicle positions come from: the live city API (plus GTFS-RT cross-check) or recordings. */
public interface PositionSource {
    /** The next round of positions. Throws when the source cannot deliver one. */
    Poll fetch();
}
