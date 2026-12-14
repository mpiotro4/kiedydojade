package pl.kiedydojade.core.parking.port;

import java.util.List;
import pl.kiedydojade.domain.parking.ParkingSpot;

/** The city's current free-space counts. */
public interface ParkingSource {
    List<ParkingSpot> fetch();
}
