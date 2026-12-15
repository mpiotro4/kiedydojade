package pl.kiedydojade.core.planner.port;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import pl.kiedydojade.domain.timetable.Ride;

/** The trip planner's question to the stored timetable: which trips go from stop A to stop B directly? */
public interface RideSearch {
    /**
     * Trips of {@code line} that stop at a pole of {@code fromName} and later at a pole of {@code toName} (names
     * without the pole code), leaving A at or after {@code after}, by departure. Looks at the service day of
     * {@code day} and the one before (trips after midnight belong to the previous day). At most {@code limit}.
     */
    List<Ride> rides(String line, String fromName, String toName, LocalDate day, Instant after, int limit);
}
