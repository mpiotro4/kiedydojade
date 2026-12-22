package pl.kiedydojade.domain.bus;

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
        double stickyPostMin,     // the trip the bus is already on stays a candidate this long after its last arrival (heavy delays)
        double maxEarlyMin,       // a bus on the road more than this ahead of a trip's timetable is not put on that trip
        double earlyWeight,       // choosing a trip, a minute ahead of the timetable counts as this many minutes late
        double maxProgressKmh,    // faster progress along the route is a position glitch, not driving
        double signalLostS) {     // on the way and no reading for longer than this = no signal

    public static TrackerSettings defaults() {
        return new TrackerSettings(150, 20, 40, 40, 50, 200, 20, 15, 60, 180, 180, 10, 3, 80, 180);
    }
}
