package pl.kiedydojade.driver.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/** The closest point of a route: [distM] away from the asked position, [alongM] from the route's start. */
data class Projection(val distM: Double, val alongM: Double)

data class LatLon(val lat: Double, val lon: Double)

/** A trip's shape in metres on a local plane. The points are [lat, lon, along_m], as the server sends them. */
class Route(points: List<List<Double>>) {
    init {
        require(points.size >= 2) { "a route needs at least 2 points" }
    }

    private val lat0 = points[0][0]
    private val lon0 = points[0][1]
    private val mPerLon = M_PER_LAT * cos(lat0 * PI / 180)
    private val x = DoubleArray(points.size) { (points[it][1] - lon0) * mPerLon }
    private val y = DoubleArray(points.size) { (points[it][0] - lat0) * M_PER_LAT }
    private val along = DoubleArray(points.size) { points[it][2] }

    val lengthM: Double = along.last()
    val points: List<LatLon> = points.map { LatLon(it[0], it[1]) }

    /** The closest point between [loM] and [hiM] along the route; null if that part is empty. */
    fun project(lat: Double, lon: Double, loM: Double = 0.0, hiM: Double = lengthM): Projection? {
        val px = (lon - lon0) * mPerLon
        val py = (lat - lat0) * M_PER_LAT
        var best: Projection? = null
        for (i in 0 until x.lastIndex) {
            if (along[i + 1] < loM || along[i] > hiM) continue
            val p = onSegment(px, py, i, loM, hiM)
            if (best == null || p.distM < best.distM) best = p
        }
        return best
    }

    /** Every place where the route passes within [maxDistM] of the position, in order: a street driven both ways has two. */
    fun passes(lat: Double, lon: Double, maxDistM: Double): List<Projection> {
        val px = (lon - lon0) * mPerLon
        val py = (lat - lat0) * M_PER_LAT
        val out = mutableListOf<Projection>()
        var best: Projection? = null     // of the current run of segments within reach
        for (i in 0 until x.lastIndex) {
            val p = onSegment(px, py, i, 0.0, lengthM)
            if (p.distM <= maxDistM) {
                if (best == null || p.distM < best.distM) best = p
            } else if (best != null) {
                out += best
                best = null
            }
        }
        if (best != null) out += best
        return out
    }

    /** Whether moving from [a] to [b] is moving along the route's direction at [alongM]. */
    fun sameWay(a: LatLon, b: LatLon, alongM: Double): Boolean {
        val i = segmentAt(alongM)
        return (b.lon - a.lon) * mPerLon * (x[i + 1] - x[i]) + (b.lat - a.lat) * M_PER_LAT * (y[i + 1] - y[i]) > 0
    }

    /** The route's direction at [alongM], degrees clockwise from north. */
    fun bearingAt(alongM: Double): Double {
        val i = segmentAt(alongM)
        return (atan2(x[i + 1] - x[i], y[i + 1] - y[i]) * 180 / PI + 360) % 360
    }

    private fun segmentAt(alongM: Double): Int = (1..along.lastIndex).first { along[it] >= alongM || it == along.lastIndex } - 1

    fun at(alongM: Double): LatLon {
        val a = alongM.coerceIn(along.first(), lengthM)
        val i = segmentAt(a)
        val span = along[i + 1] - along[i]
        val f = if (span == 0.0) 0.0 else (a - along[i]) / span
        return LatLon(lat0 + (y[i] + f * (y[i + 1] - y[i])) / M_PER_LAT, lon0 + (x[i] + f * (x[i + 1] - x[i])) / mPerLon)
    }

    private fun onSegment(px: Double, py: Double, i: Int, loM: Double, hiM: Double): Projection {
        val dx = x[i + 1] - x[i]
        val dy = y[i + 1] - y[i]
        val len2 = dx * dx + dy * dy
        val span = along[i + 1] - along[i]
        var f = if (len2 == 0.0) 0.0 else (((px - x[i]) * dx + (py - y[i]) * dy) / len2).coerceIn(0.0, 1.0)
        if (span > 0) f = f.coerceIn(((loM - along[i]) / span).coerceIn(0.0, 1.0), ((hiM - along[i]) / span).coerceIn(0.0, 1.0))
        return Projection(hypot(px - (x[i] + f * dx), py - (y[i] + f * dy)), along[i] + f * span)
    }

    private companion object {
        const val M_PER_LAT = 111_195.0
    }
}

/** Straight-line distance in metres, for short distances. */
fun distanceM(a: LatLon, b: LatLon): Double =
    hypot((a.lon - b.lon) * 111_195.0 * cos(a.lat * PI / 180), (a.lat - b.lat) * 111_195.0)
