package pl.kiedydojade.domain.timetable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import pl.kiedydojade.domain.time.Times;

/**
 * A scheduled trip. Identity is the GTFS trip_id. {@code serviceId} is the feed's kind of day (e.g. a weekday, a
 * Saturday, a Sunday or holiday timetable), which the calendar date alone does not tell.
 */
public record Trip(String tripId, String line, LocalDate serviceDate, String serviceId, String brigade,
                   String directionId, String headsign, String variant, String shapeId, List<StopTime> stops) {

    public Instant start() {
        return stops.getFirst().dep();
    }

    public Instant end() {
        return stops.getLast().arr();
    }

    /** Scheduled time at a point along the route, interpolated between stops. */
    public Instant scheduledAt(double alongM) {
        int lo = 0;
        int hi = stops.size();
        while (lo < hi) {                       // bisect_left on along
            int mid = (lo + hi) >>> 1;
            if (stops.get(mid).alongM() < alongM) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        if (lo == 0) {
            return stops.getFirst().dep();
        }
        if (lo >= stops.size()) {
            return stops.getLast().arr();
        }
        StopTime a = stops.get(lo - 1);
        StopTime b = stops.get(lo);
        double f = b.alongM() == a.alongM() ? 0.0 : (alongM - a.alongM()) / (b.alongM() - a.alongM());
        return Times.lerp(a.dep(), b.arr(), f);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Trip t && t.tripId.equals(tripId);
    }

    @Override
    public int hashCode() {
        return tripId.hashCode();
    }
}
