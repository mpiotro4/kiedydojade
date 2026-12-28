package pl.kiedydojade.driver.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import pl.kiedydojade.driver.DriveState
import pl.kiedydojade.driver.DriverViewModel
import pl.kiedydojade.driver.Gps
import pl.kiedydojade.driver.R
import pl.kiedydojade.driver.core.Phase

@Composable
fun DriveScreen(state: DriveState, model: DriverViewModel, requestLocation: () -> Unit) {
    var showStops by rememberSaveable { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding()) {
            Header(state, model)
            Notice(state, requestLocation)
            NextStop(state)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (showStops) StopList(state, model) else RouteMap(state, Modifier.fillMaxSize())
            }
            Buttons(state, model, showStops) { showStops = !showStops }
        }
    }
}

@Composable
private fun Header(state: DriveState, model: DriverViewModel) {
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.line_brigade, state.day.line, state.day.brigade), fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.trip_of, state.tripIndex + 1, state.day.trips.size, state.current.headsign),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        }
        TextButton(model::changeBrigade) { Text(stringResource(R.string.change_brigade)) }
    }
}

/** At most one line: what keeps the app from guiding, most important first. */
@Composable
private fun Notice(state: DriveState, requestLocation: () -> Unit) {
    val text = when {
        state.demoSpeed != null && !state.trip.offRoute -> stringResource(R.string.demo_note, state.demoSpeed)
        state.gps == Gps.DENIED -> stringResource(R.string.gps_denied)
        state.gps == Gps.OFF -> stringResource(R.string.gps_off)
        state.gps == Gps.WAITING -> stringResource(R.string.gps_waiting)
        state.trip.offRoute -> stringResource(R.string.off_route)
        else -> return
    }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.outlineVariant).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        if (state.gps == Gps.DENIED && state.demoSpeed == null) TextButton(requestLocation) { Text(stringResource(R.string.gps_allow)) }
    }
}

@Composable
private fun NextStop(state: DriveState) {
    val stops = state.current.stops
    val target = state.trip.target
    val stop = stops[target]
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(when {
            state.trip.phase == Phase.FINISHED -> R.string.trip_finished
            state.trip.phase == Phase.AT_STOP -> R.string.at_stop
            target == 0 -> R.string.first_stop
            else -> R.string.next_stop
        }), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stop.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 2)
        val time = if (target == stops.lastIndex) stringResource(R.string.arrival_at, hm(stop.arrival))
        else stringResource(R.string.departure_at, hm(stop.departure))
        val parts = listOfNotNull(
            state.distanceM?.takeIf { state.trip.phase == Phase.DRIVING }?.let { distance(it) }, time,
            if (stop.requestStop) stringResource(R.string.request_stop) else null,
        )
        Text(parts.joinToString(" · "), style = MaterialTheme.typography.titleMedium)
        val wait = stop.departure - state.now
        val dev = state.deviationMin
        when {
            // standing with time left: when to go matters more than how early the bus is
            wait > 0 && target != stops.lastIndex && (target == 0 || state.trip.phase == Phase.AT_STOP) ->
                Text(stringResource(R.string.departs_in, countdown(wait)), style = MaterialTheme.typography.headlineSmall)
            dev != null -> Text(deviation(dev), color = deviationColor(dev), style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Buttons(state: DriveState, model: DriverViewModel, showStops: Boolean, toggle: () -> Unit) {
    val standing = state.trip.standing
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(model::markAtStop, Modifier.weight(1f).heightIn(min = 56.dp),
                enabled = standing && state.trip.phase == Phase.DRIVING) { Text(stringResource(R.string.i_am_at_stop), textAlign = TextAlign.Center) }
            Button(model::markDeparture, Modifier.weight(1f).heightIn(min = 56.dp),
                enabled = standing && state.trip.phase == Phase.AT_STOP) { Text(stringResource(R.string.departing)) }
        }
        if (!standing) Text(stringResource(R.string.buttons_standing), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val padding = PaddingValues(horizontal = 8.dp)
            OutlinedButton({ model.showTrip(state.tripIndex - 1) }, Modifier.weight(1f), enabled = state.tripIndex > 0,
                contentPadding = padding) { Text(stringResource(R.string.previous_trip), maxLines = 1) }
            OutlinedButton(toggle, Modifier.weight(1f), contentPadding = padding) {
                Text(stringResource(if (showStops) R.string.show_map else R.string.show_stops), maxLines = 1)
            }
            OutlinedButton({ model.showTrip(state.tripIndex + 1) }, Modifier.weight(1f),
                enabled = state.tripIndex < state.day.trips.lastIndex, contentPadding = padding) {
                Text(stringResource(R.string.next_trip), maxLines = 1)
            }
        }
    }
}

@Composable
private fun StopList(state: DriveState, model: DriverViewModel) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, state.trip.target - 1))
    Column {
        Text(stringResource(R.string.set_next), Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(state = list) {
            itemsIndexed(state.current.stops, key = { _, s -> s.seq }) { i, s ->
                val left = state.trip.departures[i]
                val last = i == state.current.stops.lastIndex
                val planned = if (last) s.arrival else s.departure
                Row(Modifier.fillMaxWidth()
                    .clickable(enabled = state.trip.standing && state.trip.phase != Phase.FINISHED) { model.setTarget(i) }
                    .background(if (i == state.trip.target) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.background)
                    .padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(hm(planned))
                    Text(s.name, Modifier.weight(1f), fontWeight = if (i == state.trip.target) FontWeight.Bold else null)
                    if (left != null) {
                        val min = (left - planned) / 60.0
                        Text(deviation(min), color = deviationColor(min))
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

/** As on the site: under a minute either way is on time. */
@Composable
private fun deviation(min: Double): String = when {
    abs(min) < 1 -> stringResource(R.string.on_time)
    min > 0 -> stringResource(R.string.min_late, min.toInt())
    else -> stringResource(R.string.min_early, -min.toInt())
}

@Composable
private fun distance(m: Double): String =
    if (m < 1000) stringResource(R.string.distance_m, (m / 10).roundToInt() * 10)
    else stringResource(R.string.distance_km, String.format(Locale.forLanguageTag("pl"), "%.1f", m / 1000))

private fun countdown(s: Long): String =
    if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
