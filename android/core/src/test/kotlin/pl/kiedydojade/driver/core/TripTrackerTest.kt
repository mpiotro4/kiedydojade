package pl.kiedydojade.driver.core

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Simulated drives of two real trips of line 134, brigade 1, 2026-12-28, as /api/driver/day sent them. */
class TripTrackerTest {
    private val day = DriverApi.day(javaClass.getResource("/sample-day.json")!!.readText())

    private fun tracker(i: Int) = TripTracker(day.trips[i], day.route(day.trips[i]))

    @Test
    fun `follows both directions stop by stop and measures each departure`() {
        for ((i, trip) in day.trips.withIndex()) {
            for (noise in listOf(0.0, 8.0)) {
                val t = tracker(i)
                simulateDrive(trip, day.route(trip), lateS = 120, noiseM = noise).forEach(t::onFix)
                assertEquals(Phase.FINISHED, t.state.phase)
                assertEquals("every stop, noise $noise", trip.stops.indices.toSet(), t.state.departures.keys)
                for (s in 0 until trip.stops.lastIndex) {
                    val late = t.state.departures.getValue(s) - trip.stops[s].departure
                    assertTrue("trip $i stop $s noise $noise: $late s", abs(late - 120) <= 20)
                }
            }
        }
    }

    @Test
    fun `a request stop driven past counts as passed`() {
        val trip = day.trips[0]
        val t = tracker(0)
        simulateDrive(trip, day.route(trip), skip = setOf(4, 5, 6)).forEach(t::onFix)
        assertEquals(trip.stops.indices.toSet(), t.state.departures.keys)
        assertEquals(Phase.FINISHED, t.state.phase)
    }

    @Test
    fun `minutes against the timetable while driving`() {
        val trip = day.trips[0]
        val t = tracker(0)
        assertNull(t.deviationMin(trip.stops[0].departure))
        val seen = mutableListOf<Double>()
        for (fix in simulateDrive(trip, day.route(trip), lateS = 180)) {
            val s = t.onFix(fix)
            if (s.phase == Phase.DRIVING && s.target in 2..20) seen += t.deviationMin(fix.time)!!
        }
        assertTrue("average ${seen.average()}", abs(seen.average() - 3.0) < 0.5)
    }

    @Test
    fun `waiting for the first departure is not being early`() {
        val trip = day.trips[0]
        val t = tracker(0)
        val first = trip.stops[0]
        for (s in 0..20) t.onFix(Fix(first.lat, first.lon, first.departure - 300 + s, 0.0))
        assertEquals(Phase.AT_STOP, t.state.phase)
        assertEquals(0, t.state.target)
        assertNull(t.deviationMin(first.departure - 200))
        assertEquals(1.0, t.deviationMin(first.departure + 60)!!, 0.01)
    }

    @Test
    fun `waiting for the trip further along its route is not a departure`() {
        val trip = day.trips[0]
        val route = day.route(trip)
        for (place in listOf(70.0, 600.0)) {
            val t = tracker(0)
            val p = route.at(place)
            for (s in -300..100) t.onFix(Fix(p.lat, p.lon, trip.stops[0].departure + s, 0.0))
            assertTrue("at $place m", 0 !in t.state.departures)
        }
    }

    @Test
    fun `opened in the middle of a trip it finds the place and invents nothing behind`() {
        val trip = day.trips[1]
        val t = tracker(1)
        val from = trip.stops[12].departure + 30
        simulateDrive(trip, day.route(trip)).filter { it.time >= from }.forEach(t::onFix)
        assertEquals((13..trip.stops.lastIndex).toSet(), t.state.departures.keys)
    }

    @Test
    fun `a gap without signal does not lose the bus`() {
        val trip = day.trips[0]
        val t = tracker(0)
        val gap = trip.stops[8].departure..trip.stops[11].departure
        simulateDrive(trip, day.route(trip)).filter { it.time !in gap }.forEach(t::onFix)
        assertEquals(trip.stops.indices.toSet(), t.state.departures.keys)
    }

    @Test
    fun `off the route is reported and the bus is found again after the detour`() {
        val trip = day.trips[0]
        val t = tracker(0)
        val detour = trip.stops[8].departure..trip.stops[11].departure
        var reported = false
        for (fix in simulateDrive(trip, day.route(trip))) {
            val s = t.onFix(if (fix.time in detour) fix.copy(lat = fix.lat + 0.004, lon = fix.lon + 0.006) else fix)
            reported = reported || s.offRoute
        }
        assertTrue(reported)
        assertFalse(t.state.offRoute)
        assertEquals(Phase.FINISHED, t.state.phase)
    }

    @Test
    fun `the buttons work only while standing`() {
        val trip = day.trips[0]
        val t = tracker(0)
        val drive = simulateDrive(trip, day.route(trip)).toList()
        val moving = drive.first { it.speedMps!! > 3 && it.time > trip.stops[3].departure + 25 }
        drive.filter { it.time <= moving.time }.forEach(t::onFix)
        val target = t.state.target
        assertFalse(t.state.standing)
        t.markAtStop()
        assertEquals(Phase.DRIVING, t.state.phase)

        // stands well before the pole, so the GPS alone would not call it a stop
        for (s in 1..5) t.onFix(moving.copy(time = moving.time + s, speedMps = 0.0))
        assertTrue(t.state.standing)
        t.markAtStop()
        assertEquals(Phase.AT_STOP, t.state.phase)
        t.markDeparture(moving.time + 6)
        assertEquals(target + 1, t.state.target)
        assertEquals(moving.time + 6, t.state.departures[target])

        t.setTarget(target)
        assertEquals(target, t.state.target)
        assertNull(t.state.departures[target])
    }

    /** 2 km out along a street and 2 km back; a stop at the start, at the far end, half-way back and at the end. */
    @Test
    fun `on a street driven both ways the direction of travel settles which pass it is`() {
        val far = 21.0 + 2000 / (111_195.0 * kotlin.math.cos(Math.toRadians(52.0)))
        val route = Route(listOf(listOf(52.0, 21.0, 0.0), listOf(52.0, far, 2000.0), listOf(52.0, 21.0, 4000.0)))
        fun stop(i: Int, along: Double, time: Long) = route.at(along).let {
            Stop(i, "s$i", "S $i", it.lat, it.lon, time, time, along, false)
        }
        val trip = Trip("t", "h", "v", "s", listOf(stop(0, 0.0, 0), stop(1, 2000.0, 200), stop(2, 3000.0, 300), stop(3, 4000.0, 400)))
        val t = TripTracker(trip, route)
        // 200 s late, on the way back: by the clock alone it would be taken for the way out
        for (s in 0..40) {
            val p = route.at(2500.0 + s * 10)
            t.onFix(Fix(p.lat, p.lon, 50L + s, 10.0))
        }
        assertEquals(2, t.state.target)
        assertEquals(2900.0, t.state.alongM!!, 5.0)
    }

    @Test
    fun `picks the trip under way`() {
        val (a, b) = day.trips
        assertEquals(0, day.tripIndexAt(a.stops[0].departure - 3600))
        assertEquals(0, day.tripIndexAt(a.stops[5].departure))
        assertEquals(1, day.tripIndexAt(a.stops.last().arrival + 60))
        assertEquals(1, day.tripIndexAt(b.stops.last().arrival + 7200))
        assertNotNull(day.route(a))
    }
}
