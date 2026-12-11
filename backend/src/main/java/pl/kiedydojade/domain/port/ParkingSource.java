package pl.kiedydojade.domain.port;

import java.util.List;
import pl.kiedydojade.domain.model.ParkingSpot;

/** The city's current free-space counts. */
public interface ParkingSource {
    List<ParkingSpot> fetch();
}
