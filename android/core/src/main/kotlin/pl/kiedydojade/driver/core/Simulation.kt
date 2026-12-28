package pl.kiedydojade.driver.core

import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * A made-up drive of a trip, one fix a second: for the tests and for the debug build's "Przejazd próbny", so the app can
 * be tried without a bus. Leaves each stop [lateS] after its timetable time, stands [dwellS] at it (not at [skip]).
 */
fun simulateDrive(
    trip: Trip, route: Route, lateS: Int = 0, dwellS: Int = 15, noiseM: Double = 0.0, skip: Set<Int> = emptySet(),
    leadS: Int = 60, random: Random = Random(1),
): Sequence<Fix> = sequence {
    val stops = trip.stops
    fun fix(alongM: Double, time: Long, speed: Double): Fix {
        val p = route.at(alongM)
        fun jitter() = if (noiseM == 0.0) 0.0 else (random.nextDouble() * 2 - 1) * noiseM / 111_195.0
        return Fix(p.lat + jitter(), p.lon + jitter() * 1.6, time, speed, accuracyM = 5.0 + noiseM)
    }

    var t = stops[0].departure + lateS - leadS
    for (i in 0 until stops.lastIndex) {
        val from = stops[i]
        val to = stops[i + 1]
        val leave = max(t, from.departure + lateS)
        while (t < leave) yield(fix(from.alongM, t++, 0.0))
        val dwell = if (i + 1 in skip) 0 else dwellS
        val arrive = max(t + 5, to.departure + lateS - dwell)
        val driveS = (arrive - t).toDouble()
        val speed = (to.alongM - from.alongM) / driveS
        val start = t
        while (t < arrive) {
            yield(fix(from.alongM + min(1.0, (t - start) / driveS) * (to.alongM - from.alongM), t, speed))
            t++
        }
    }
    repeat(30) { yield(fix(stops.last().alongM, t++, 0.0)) }
}
