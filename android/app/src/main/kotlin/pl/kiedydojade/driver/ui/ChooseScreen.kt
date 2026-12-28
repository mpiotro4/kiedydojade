package pl.kiedydojade.driver.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import pl.kiedydojade.driver.BuildConfig
import pl.kiedydojade.driver.ChooseState
import pl.kiedydojade.driver.DriverViewModel
import pl.kiedydojade.driver.LoadError
import pl.kiedydojade.driver.R
import pl.kiedydojade.driver.WARSAW

@Composable
fun ChooseScreen(state: ChooseState, model: DriverViewModel) {
    var search by rememberSaveable { mutableStateOf("") }
    val today = LocalDate.now(WARSAW)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.choose_title), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                if (BuildConfig.DEBUG) TextButton(model::startDemo) { Text(stringResource(R.string.demo)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((date, label) in listOf(today.minusDays(1) to R.string.yesterday, today to R.string.today,
                    today.plusDays(1) to R.string.tomorrow)) {
                    FilterChip(state.date == date, { model.setDate(date) }, { Text(stringResource(label)) })
                }
            }
            OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.line)) })
            val options = state.options
            if (options != null) {
                val lines = options.lines.filter { it.contains(search.trim(), ignoreCase = true) }
                    .sortedBy { !it.startsWith(search.trim(), ignoreCase = true) }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(lines, key = { it }) { line ->
                        FilterChip(line == options.line, { model.load(line) }, { Text(line) })
                    }
                }
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { error ->
                Text(when (error) {
                    LoadError.NETWORK -> stringResource(R.string.error_network)
                    LoadError.BUSY -> stringResource(R.string.error_busy)
                    LoadError.SERVER -> stringResource(R.string.error_server, state.status)
                }, color = MaterialTheme.colorScheme.error)
                Button({ model.load(options?.line) }) { Text(stringResource(R.string.retry)) }
            }
            if (options != null) {
                Text(stringResource(R.string.brigades_of, options.line), style = MaterialTheme.typography.titleMedium)
                if (options.brigades.isEmpty()) Text(stringResource(R.string.no_brigades))
                LazyColumn {
                    items(options.brigades, key = { it.brigade }) { b ->
                        Column(Modifier.fillMaxWidth().clickable(enabled = !state.loading) { model.chooseBrigade(b.brigade) }
                            .padding(vertical = 14.dp)) {
                            Text(stringResource(R.string.brigade, b.brigade), fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.brigade_hours, hm(b.start), hm(b.end), b.trips),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
