package pl.kiedydojade.core.port;

import java.util.List;
import pl.kiedydojade.domain.ParkingSpot;

/** The city's current free-space counts. */
public interface ParkingSource {
    List<ParkingSpot> fetch();
}
