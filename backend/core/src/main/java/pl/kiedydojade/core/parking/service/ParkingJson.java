package pl.kiedydojade.core.parking.service;

import java.util.List;

/** The JSON of the parking page. */
public final class ParkingJson {
    private ParkingJson() {}

    public record Lot(String id, String name, Integer capacity, Double lat, Double lon, int free, String at,
                      boolean stale) {}

    public record Point(int minute, int free) {}

    public record ProfilePoint(int minute, double avg, double p10, double p90, int samples) {}

    public record Chart(String lotId, String name, Integer capacity, int weekday, String weekdayName, String date,
                        int days, int bucketMin, List<ProfilePoint> profile, List<Point> day) {}
}
