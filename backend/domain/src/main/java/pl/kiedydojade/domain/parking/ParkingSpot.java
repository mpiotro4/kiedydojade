package pl.kiedydojade.domain.parking;

/** One car park as the city reports it right now. {@code capacity}, {@code lat}, {@code lon} are null if the feed has none. */
public record ParkingSpot(String id, String name, Integer capacity, Double lat, Double lon, int free) {}
