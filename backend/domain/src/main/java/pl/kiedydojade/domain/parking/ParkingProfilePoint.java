package pl.kiedydojade.domain.parking;

/** What the free spaces were at one time of day (a bucket starting at {@code minuteOfDay}) over the stored days; p10/p90 = typical range. */
public record ParkingProfilePoint(int minuteOfDay, double avgFree, double p10, double p90, int samples) {}
