package pl.kiedydojade.driver

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import pl.kiedydojade.driver.core.BrigadeDay
import pl.kiedydojade.driver.core.Brigades
import pl.kiedydojade.driver.core.DriverApi
import pl.kiedydojade.driver.core.Fix
import pl.kiedydojade.driver.core.Phase
import pl.kiedydojade.driver.core.Route
import pl.kiedydojade.driver.core.Trip
import pl.kiedydojade.driver.core.TripState
import pl.kiedydojade.driver.core.TripTracker
import pl.kiedydojade.driver.core.simulateDrive
import pl.kiedydojade.driver.source.DriverRepository
import pl.kiedydojade.driver.source.GpsSource
import pl.kiedydojade.driver.source.ServerException

/** Timetables are in Warsaw time wherever the phone thinks it is. */
val WARSAW: ZoneId = ZoneId.of("Europe/Warsaw")

enum class LoadError { NETWORK, BUSY, SERVER }

data class ChooseState(
    val date: LocalDate, val options: Brigades? = null, val loading: Boolean = false,
    val error: LoadError? = null, val status: Int = 0,
)

enum class Gps { DENIED, OFF, WAITING, OK }

data class DriveState(
    val day: BrigadeDay, val tripIndex: Int, val route: Route, val trip: TripState, val now: Long,
    val deviationMin: Double?, val distanceM: Double?, val fix: Fix?, val gps: Gps, val demoSpeed: Int?,
) {
    val current: Trip get() = day.trips[tripIndex]
}

/** The app's one state holder: choosing a brigade ([drive] is null), then driving its day. Everything runs on the main thread. */
class DriverViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = DriverRepository(BuildConfig.SERVER_URL, app.filesDir)
    private val gps = GpsSource(app)

    private val _choose = MutableStateFlow(ChooseState(LocalDate.now(WARSAW)))
    val choose: StateFlow<ChooseState> = _choose.asStateFlow()
    private val _drive = MutableStateFlow<DriveState?>(null)
    val drive: StateFlow<DriveState?> = _drive.asStateFlow()

    private var tracker: TripTracker? = null
    private var loading: Job? = null
    private var ticking: Job? = null
    private var demo: Job? = null
    private var visible = false

    init {
        viewModelScope.launch {
            val saved = repository.savedDay()
            // a day whose last trip ended a while ago is not offered again
            if (saved != null && saved.trips.last().stops.last().arrival > clock() - RESUME_S) open(saved) else load(null)
        }
    }

    // choosing

    fun setDate(date: LocalDate) {
        _choose.update { it.copy(date = date) }
        load(_choose.value.options?.line)
    }

    fun load(line: String?) {
        loading?.cancel()
        _choose.update { it.copy(loading = true, error = null) }
        loading = viewModelScope.launch {
            fetching {
                val options = repository.brigades(line, _choose.value.date)
                _choose.update { it.copy(options = options, loading = false) }
            }
        }
    }

    fun chooseBrigade(brigade: String) {
        val options = _choose.value.options ?: return
        loading?.cancel()
        _choose.update { it.copy(loading = true, error = null) }
        loading = viewModelScope.launch {
            fetching {
                val day = repository.day(options.line, brigade, options.date)
                _choose.update { it.copy(loading = false) }
                open(day)
            }
        }
    }

    private suspend fun fetching(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: ServerException) {
            val busy = e.status == 429 || e.status == 503
            _choose.update { it.copy(loading = false, error = if (busy) LoadError.BUSY else LoadError.SERVER, status = e.status) }
        } catch (_: IOException) {
            _choose.update { it.copy(loading = false, error = LoadError.NETWORK) }
        } catch (_: SerializationException) {
            _choose.update { it.copy(loading = false, error = LoadError.SERVER) }
        }
    }

    // driving

    private fun open(day: BrigadeDay) {
        startTrip(day, day.tripIndexAt(clock()), null)
        if (visible) startGps()
    }

    fun showTrip(index: Int) {
        val d = _drive.value ?: return
        if (index !in d.day.trips.indices) return
        startTrip(d.day, index, d.demoSpeed)
        if (d.demoSpeed != null) runDemo(d.demoSpeed)
    }

    private fun startTrip(day: BrigadeDay, index: Int, demoSpeed: Int?) {
        val trip = day.trips[index]
        val route = day.route(trip)
        val t = TripTracker(trip, route)
        tracker = t
        val old = _drive.value
        val now = if (demoSpeed != null) trip.stops[0].departure else clock()
        _drive.value = DriveState(day, index, route, t.state, now, null, null, if (demoSpeed == null) old?.fix else null,
            if (demoSpeed != null) Gps.OK else gpsState(old?.fix), demoSpeed)
    }

    fun changeBrigade() {
        stopDemo()
        stopGps()
        tracker = null
        _drive.value = null
        viewModelScope.launch { repository.forgetDay() }
        if (_choose.value.options == null) load(null)
    }

    fun markAtStop() = correct { it.markAtStop() }
    fun markDeparture() = correct { it.markDeparture(_drive.value!!.now) }
    fun setTarget(stop: Int) = correct { it.setTarget(stop) }

    private fun correct(action: (TripTracker) -> Unit) {
        val d = _drive.value ?: return
        tracker?.let(action)
        refresh(d.fix, d.now)
    }

    private fun onFix(fix: Fix, now: Long) {
        tracker?.onFix(fix)
        refresh(fix, now)
    }

    private fun refresh(fix: Fix?, now: Long) {
        val t = tracker ?: return
        val d = _drive.value ?: return
        _drive.value = d.copy(trip = t.state, now = now, deviationMin = t.deviationMin(now), distanceM = t.distanceToTargetM(),
            fix = fix, gps = if (d.demoSpeed != null) Gps.OK else gpsState(fix))
        val finished = t.state.departures[t.trip.stops.lastIndex] ?: return
        if (t.state.phase == Phase.FINISHED && now - finished > NEXT_TRIP_S && d.tripIndex < d.day.trips.lastIndex) {
            showTrip(d.tripIndex + 1)
        }
    }

    private fun gpsState(fix: Fix?): Gps = when {
        !gps.allowed() -> Gps.DENIED
        !gps.enabled() -> Gps.OFF
        fix == null || clock() - fix.time > GPS_LOST_S -> Gps.WAITING
        else -> Gps.OK
    }

    /** The screen came up or the permission was given. */
    fun onVisible() {
        visible = true
        if (_drive.value != null && _drive.value?.demoSpeed == null) startGps()
    }

    fun onHidden() {
        visible = false
        stopGps()
    }

    private fun startGps() {
        gps.start { if (_drive.value?.demoSpeed == null) onFix(it, clock()) }
        ticking?.cancel()
        ticking = viewModelScope.launch {       // the minutes run also while no new reading comes
            while (isActive) {
                gps.start { if (_drive.value?.demoSpeed == null) onFix(it, clock()) }
                _drive.value?.let { if (it.demoSpeed == null) refresh(it.fix, clock()) }
                delay(1000)
            }
        }
    }

    private fun stopGps() {
        ticking?.cancel()
        gps.stop()
    }

    // a made-up drive of the bundled sample day; the button is only in debug builds

    fun startDemo() {
        loading?.cancel()
        stopGps()
        val text = getApplication<Application>().assets.open("sample-day.json").bufferedReader().use { it.readText() }
        startTrip(DriverApi.day(text), 0, DEMO_SPEED)
        runDemo(DEMO_SPEED)
    }

    private fun runDemo(speed: Int) {
        stopDemo()
        val d = _drive.value ?: return
        demo = viewModelScope.launch {
            for (fix in simulateDrive(d.current, d.route, lateS = 150, noiseM = 4.0)) {
                onFix(fix, fix.time)
                delay(1000L / speed)
            }
            val next = d.tripIndex + 1
            if (next in d.day.trips.indices) showTrip(next)
        }
    }

    private fun stopDemo() {
        demo?.cancel()
        demo = null
    }

    override fun onCleared() {
        stopGps()
    }

    private fun clock() = System.currentTimeMillis() / 1000

    private companion object {
        const val DEMO_SPEED = 5
        const val GPS_LOST_S = 10
        const val NEXT_TRIP_S = 60
        const val RESUME_S = 2 * 3600
    }
}
