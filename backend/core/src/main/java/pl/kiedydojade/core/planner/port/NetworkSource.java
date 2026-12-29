package pl.kiedydojade.core.planner.port;

import java.time.LocalDate;
import pl.kiedydojade.core.planner.network.TransitNetwork;

/** Where the trip planner's timetable comes from: every bus, tram and metro line of several days at once. */
public interface NetworkSource {
    /** The service days from {@code first}, {@code days} of them; days the feed does not have are simply empty. */
    TransitNetwork load(LocalDate first, int days);
}
