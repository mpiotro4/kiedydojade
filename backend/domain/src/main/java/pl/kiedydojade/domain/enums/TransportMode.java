package pl.kiedydojade.domain.enums;

import java.util.Optional;

/** The kinds of vehicle the trip planner uses, by the feed's {@code route_type}. Trains are left out. */
public enum TransportMode {
    METRO("1"), TRAM("0"), BUS("3");

    private final String routeType;

    TransportMode(String routeType) {
        this.routeType = routeType;
    }

    public static Optional<TransportMode> ofRouteType(String routeType) {
        for (TransportMode m : values()) {
            if (m.routeType.equals(routeType)) {
                return Optional.of(m);
            }
        }
        return Optional.empty();
    }
}
