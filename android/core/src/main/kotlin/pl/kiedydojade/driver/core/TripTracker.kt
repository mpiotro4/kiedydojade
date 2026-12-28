package pl.kiedydojade.driver.core

import kotlin.math.abs

/** One GPS reading. [time]: epoch seconds. [speedMps]: null when the receiver does not say. */
data class Fix(val lat: Double, val lon: Double, val time: Long, val speedMps: Double? = null, val accuracyM: Double = 5.0)

enum class Phase { DRIVING, AT_STOP, FINISHED }

/**
 * What the driver sees. [target]: the index of the stop the bus stands at or drives to.
 * [alongM]: null until the bus has been seen on the route. [standing]: the correction buttons are allowed.
 */
data class TripState(
    val phase: Phase, val target: Int, val alongM: Double?, val offRoute: Boolean, val standing: Boolean,
    val departures: Map<Int, Long>,
)

/**
 * Follows one trip on the phone, from GPS alone: where on the route the bus is, which stop is next, when it stopped and
 * when it left. The buttons ("Stoję na przystanku", "Odjazd") only correct it.
 *
 * Not thread-safe: feed it from one thread.
 */
class TripTracker(val trip: Trip, private val route: Route) {
    private val stops = trip.stops
    private var phase = Phase.DRIVING
    private var target = 0
    private var along: Double? = null
    private var peak = 0.0                 // the farthest place reached since the bus was last found
    private var last: Fix? = null
    private var farFixes = 0
    private var stillSince: Fix? = null
    private val departures = sortedMapOf<Int, Long>()

    val state: TripState
        get() = TripState(phase, target, along, farFixes >= OFF_ROUTE_FIXES, standing(), departures.toMap())

    fun onFix(fix: Fix): TripState {
        val prev = last
        if (prev != null && fix.time <= prev.time || fix.accuracyM > MAX_ACCURACY_M) return state
        last = fix
        trackStanding(fix)
        if (phase == Phase.FINISHED) return state
        var before = along
        var p = locate(fix, prev)
        if (p != null && before != null && p < peak - BACKWARDS_M) {   // driving back: found on the wrong pass of the street
            before = null
            along = null
            p = locate(fix, prev)
        }
        if (p == null) {
            farFixes++
            return state
        }
        farFixes = 0
        // the bus waits somewhere further along the route for a trip that has not begun: not on it yet
        if (before == null && fix.time < stops[0].departure && p > stops[0].alongM + JOIN_START_M) {
            along = null
            return state
        }
        along = p
        if (before == null) {
            join(p, fix)
            peak = p
        } else {
            peak = maxOf(peak, p)
            advance(before, p, prev!!.time, fix.time)
        }
        if (phase == Phase.DRIVING && standing() && abs(stops[target].alongM - p) <= AT_STOP_M) arrive()
        return state
    }

    /** "Stoję na przystanku": the bus is at the next stop although the GPS does not show it. Only while standing. */
    fun markAtStop(): TripState {
        if (standing() && phase == Phase.DRIVING) {
            along = stops[target].alongM
            arrive()
        }
        return state
    }

    /** "Odjazd": leaving the stop now, before the GPS shows it. Only while standing at a stop. */
    fun markDeparture(now: Long): TripState {
        if (standing() && phase == Phase.AT_STOP) depart(now)
        return state
    }

    /** The driver says which stop is next, when the app got it wrong. Only while standing. */
    fun setTarget(index: Int): TripState {
        if (standing() && index in stops.indices) {
            target = index
            phase = Phase.DRIVING
            departures.keys.filter { it >= index }.forEach(departures::remove)
            // search from here on: the old place may be on the other pass of the same street
            along = if (index == 0) stops[0].alongM else stops[index - 1].alongM
            peak = along!!
            farFixes = 0
        }
        return state
    }

    /**
     * Minutes against the timetable: positive late, negative early. Between stops against the time interpolated along
     * the route. Null before the first departure is due (the bus is only waiting) and until the bus is on the route.
     */
    fun deviationMin(now: Long): Double? {
        val a = along ?: return null
        val seconds = when (phase) {
            Phase.FINISHED -> departures[stops.lastIndex]?.let { it - stops.last().arrival } ?: return null
            Phase.AT_STOP -> {
                val s = stops[target]
                when {
                    now > s.departure -> now - s.departure
                    target == 0 -> return null
                    now < s.arrival -> now - s.arrival
                    else -> 0
                }
            }
            Phase.DRIVING -> {
                if (target == 0) {
                    if (now <= stops[0].departure) return null else now - stops[0].departure
                } else {
                    now - scheduledAt(a)
                }
            }
        }
        return seconds / 60.0
    }

    fun distanceToTargetM(): Double? = along?.let { maxOf(0.0, stops[target].alongM - it) }

    /** The timetable's time at a place between the last stop left and the next one. */
    private fun scheduledAt(alongM: Double): Long {
        val a = stops[target - 1]
        val b = stops[target]
        val span = b.alongM - a.alongM
        val f = if (span <= 0) 1.0 else ((alongM - a.alongM) / span).coerceIn(0.0, 1.0)
        return a.departure + (f * (b.arrival - a.departure)).toLong()
    }

    /** The place on the route, searched near the last one so that a street driven both ways is not mixed up. */
    private fun locate(fix: Fix, prev: Fix?): Double? {
        val reach = OFF_ROUTE_M + fix.accuracyM
        val a = along
        if (a == null) {
            var passes = route.passes(fix.lat, fix.lon, reach)
            val from = prev?.let { LatLon(it.lat, it.lon) }
            val to = LatLon(fix.lat, fix.lon)
            if (from != null && distanceM(from, to) > MOVED_M) {
                passes = passes.filter { route.sameWay(from, to, it.alongM) }
            }
            // several passes about as close (a street driven both ways): the one the timetable expects around now
            val closest = passes.minOfOrNull { it.distM } ?: return null
            return passes.filter { it.distM <= closest + SAME_STREET_M }.minBy { abs(timeAt(it.alongM) - fix.time) }.alongM
        }
        val ahead = a + MAX_SPEED_MPS * (fix.time - (prev?.time ?: fix.time)) + SLACK_M
        val near = route.project(fix.lat, fix.lon, a - SLACK_M, ahead)
        if (near != null && near.distM <= reach) return near.alongM
        // after a detour the bus rejoins further on
        if (farFixes >= OFF_ROUTE_FIXES) {
            return route.passes(fix.lat, fix.lon, reach).firstOrNull { it.alongM >= a - SLACK_M }?.alongM
        }
        return null
    }

    private fun timeAt(alongM: Double): Long {
        val i = stops.indexOfFirst { it.alongM >= alongM }
        if (i <= 0) return if (i == 0) stops[0].departure else stops.last().arrival
        val a = stops[i - 1]
        val b = stops[i]
        val span = b.alongM - a.alongM
        val f = if (span <= 0) 1.0 else (alongM - a.alongM) / span
        return a.departure + (f * (b.arrival - a.departure)).toLong()
    }

    /** First seen on the route: stops already behind are not filled in with guessed times. */
    private fun join(p: Double, fix: Fix) {
        // around the first stop before its departure the trip has not begun, even past the pole
        target = if (p <= stops[0].alongM + JOIN_START_M && fix.time <= stops[0].departure + 60) 0
        else stops.indexOfFirst { it.alongM > p - PASSED_M }.let { if (it < 0) stops.lastIndex else it }
        phase = Phase.DRIVING
        departures.keys.filter { it >= target }.forEach(departures::remove)
    }

    private fun advance(from: Double, to: Double, fromTime: Long, toTime: Long) {
        while (phase != Phase.FINISHED) {
            val stop = stops[target]
            if (target == stops.lastIndex) {
                if (phase == Phase.DRIVING && to >= stop.alongM - 5) arrive()
                return
            }
            if (to <= stop.alongM + PASSED_M) return
            // waiting a little past the first pole is not a departure
            if (target == 0 && (standing() || toTime < stop.departure - EARLY_START_S)) return
            // moved off, or went past without stopping: the time at the pole lies between the two fixes
            val f = if (to > from) ((stop.alongM - from) / (to - from)).coerceIn(0.0, 1.0) else 1.0
            depart(fromTime + (f * (toTime - fromTime)).toLong())
        }
    }

    private fun arrive() {
        if (target == stops.lastIndex) {
            departures[target] = last?.time ?: return
            phase = Phase.FINISHED
        } else {
            phase = Phase.AT_STOP
        }
    }

    private fun depart(time: Long) {
        departures[target] = time
        target++
        phase = Phase.DRIVING
    }

    /** Standing: for [STILL_S] the position stayed within a few metres and the receiver reported no speed. */
    private fun trackStanding(fix: Fix) {
        val since = stillSince
        val moving = (fix.speedMps ?: 0.0) > STILL_MPS ||
            since != null && distanceM(LatLon(since.lat, since.lon), LatLon(fix.lat, fix.lon)) > STILL_M
        if (since == null || moving) stillSince = if (moving && (fix.speedMps ?: 0.0) > STILL_MPS) null else fix
    }

    private fun standing(): Boolean {
        val since = stillSince ?: return false
        return (last?.time ?: return false) - since.time >= STILL_S
    }

    companion object {
        const val MAX_ACCURACY_M = 60.0
        const val OFF_ROUTE_M = 45.0
        const val OFF_ROUTE_FIXES = 5
        const val MAX_SPEED_MPS = 25.0
        const val SLACK_M = 80.0
        const val AT_STOP_M = 45.0
        const val PASSED_M = 25.0
        const val BACKWARDS_M = 150.0
        const val MOVED_M = 5.0
        const val SAME_STREET_M = 20.0
        const val JOIN_START_M = 150.0
        const val EARLY_START_S = 90
        const val STILL_S = 3
        const val STILL_M = 10.0
        const val STILL_MPS = 1.0
    }
}
