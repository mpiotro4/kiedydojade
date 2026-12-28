package pl.kiedydojade.driver.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy

/*
 * What /api/driver sends; the same records as DriverJson in the backend, change both together.
 * Times are epoch seconds.
 */

@Serializable
data class Brigade(val brigade: String, val start: Long, val end: Long, val trips: Int)

@Serializable
data class Brigades(val lines: List<String>, val line: String, val date: String, val brigades: List<Brigade>)

/** [alongM]: metres from the start of the trip's shape. [name] carries the pole number ("Żerań FSO 03"). */
@Serializable
data class Stop(
    val seq: Int, val stopId: String, val name: String, val lat: Double, val lon: Double,
    val arrival: Long, val departure: Long, val alongM: Double, val requestStop: Boolean,
)

@Serializable
data class Trip(val tripId: String, val headsign: String, val variant: String, val shapeId: String, val stops: List<Stop>)

/** A brigade's whole service day, all the app needs to drive without a connection. [shapes]: id → [lat, lon, along_m]. */
@Serializable
data class BrigadeDay(
    val line: String, val brigade: String, val date: String, val trips: List<Trip>,
    val shapes: Map<String, List<List<Double>>>,
) {
    fun route(trip: Trip): Route = Route(shapes.getValue(trip.shapeId))

    /** The trip under way at [now], else the next one; after the last trip, the last one. */
    fun tripIndexAt(now: Long): Int =
        trips.indexOfFirst { it.stops.last().arrival >= now }.let { if (it < 0) trips.lastIndex else it }
}

object DriverApi {
    @OptIn(ExperimentalSerializationApi::class)
    val json = Json {
        ignoreUnknownKeys = true
        namingStrategy = JsonNamingStrategy.SnakeCase
    }

    fun brigades(text: String): Brigades = json.decodeFromString(text)
    fun day(text: String): BrigadeDay = json.decodeFromString(text)
}
