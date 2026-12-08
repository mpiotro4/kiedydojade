package pl.kiedydojade.domain.model;

/** Parameters of the matching logic. */
public record TrackerSettings(
        double maxDistM,          // farther than this from a trip's shape = not on that trip
        double preMin,            // a trip is a candidate from this long before its first departure...
        double postMin,           // ...until this long after its last arrival
        double minMoveM,          // forward movement needed to confirm direction
        double radiusM,           // "at the stop"
        double terminusRadiusM,   // buses park in layover bays short of the last stop point
        double dwellMinS,         // standing this long at a stop = dwell
        double parkedMoveM,       // moved less than this since the previous reading = standing
        int historyLen,
        double backwardsWindowS,
        double stickyPostMin) {   // the trip the bus is already on stays a candidate this long after its last arrival (heavy delays)

    public static TrackerSettings defaults() {
        return new TrackerSettings(150, 20, 40, 40, 50, 200, 20, 15, 60, 180, 180);
    }
}
