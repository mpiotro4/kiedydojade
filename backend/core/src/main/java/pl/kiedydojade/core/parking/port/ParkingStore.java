package pl.kiedydojade.core.parking.port;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import pl.kiedydojade.domain.parking.ParkingProfilePoint;
import pl.kiedydojade.domain.parking.ParkingSample;
import pl.kiedydojade.domain.parking.ParkingSpot;

/** Saved free-space readings, and what can be said about them. */
public interface ParkingStore {
    void save(Instant at, List<ParkingSpot> spots);

    /** Every known lot with its newest reading; {@code lastAt} per lot id. */
    List<Latest> latest();

    /** Readings of one lot in [from, to). */
    List<ParkingSample> samples(String lotId, Instant from, Instant to);

    /**
     * The typical day: average and 10th/90th percentile of free spaces per {@code bucketMin}-minute slot, over all
     * stored days with the given ISO weekday (1 = Monday), Warsaw time.
     */
    List<ParkingProfilePoint> profile(String lotId, int isoWeekday, int bucketMin);

    /** Distinct stored days of this weekday (how much history the profile rests on). */
    int daysOf(String lotId, int isoWeekday);

    record Latest(ParkingSpot spot, Instant at) {}
}
