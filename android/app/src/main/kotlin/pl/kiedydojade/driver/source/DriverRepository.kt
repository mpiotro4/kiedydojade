package pl.kiedydojade.driver.source

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import pl.kiedydojade.driver.core.Brigades
import pl.kiedydojade.driver.core.BrigadeDay
import pl.kiedydojade.driver.core.DriverApi

/** The server answered, but not with the data. */
class ServerException(val status: Int) : IOException("server answered $status")

/** Downloads from the server and keeps the chosen brigade's day on the phone, so driving needs no connection. */
class DriverRepository(private val server: String, private val dir: File) {
    private val saved get() = File(dir, "day.json")

    suspend fun brigades(line: String?, date: LocalDate): Brigades =
        DriverApi.brigades(get("/api/driver/brigades", "line" to line.orEmpty(), "date" to date.toString()))

    /** Also saved, replacing the previous one. */
    suspend fun day(line: String, brigade: String, date: String): BrigadeDay {
        val text = get("/api/driver/day", "line" to line, "brigade" to brigade, "date" to date)
        val day = DriverApi.day(text)
        withContext(Dispatchers.IO) {
            val part = File(dir, "day.json.part")
            part.writeText(text)
            part.renameTo(saved)
        }
        return day
    }

    /** The day being driven when the app was last open; null if none or unreadable. */
    suspend fun savedDay(): BrigadeDay? = withContext(Dispatchers.IO) {
        try {
            if (saved.exists()) DriverApi.day(saved.readText()) else null
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null        // written by another version of the app
        }
    }

    suspend fun forgetDay() {
        withContext(Dispatchers.IO) { saved.delete() }
    }

    private suspend fun get(path: String, vararg query: Pair<String, String>): String = withContext(Dispatchers.IO) {
        val q = query.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        val c = URL("$server$path?$q").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            if (c.responseCode != HttpURLConnection.HTTP_OK) throw ServerException(c.responseCode)
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
