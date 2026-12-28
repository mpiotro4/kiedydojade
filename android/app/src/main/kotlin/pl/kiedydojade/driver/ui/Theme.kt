package pl.kiedydojade.driver.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import java.time.Instant
import java.time.format.DateTimeFormatter
import pl.kiedydojade.driver.WARSAW

/** The site's colours (frontend/src/shared/theme.css). */
private val light = lightColorScheme(
    primary = Color(0xFF2B6CB0), secondaryContainer = Color(0xFFBEE3F8), background = Color.White, surface = Color.White, onBackground = Color(0xFF1A202C),
    onSurface = Color(0xFF1A202C), onSurfaceVariant = Color(0xFF4A5568), outlineVariant = Color(0xFFE2E8F0),
)
private val dark = darkColorScheme(
    primary = Color(0xFF63B3ED), secondaryContainer = Color(0xFF2A4365), background = Color(0xFF12161C), surface = Color(0xFF12161C), onBackground = Color(0xFFE2E8F0),
    onSurface = Color(0xFFE2E8F0), onSurfaceVariant = Color(0xFFA0AEC0), outlineVariant = Color(0xFF2D3748),
)

@Composable
fun DriverTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, content = content)
}

/** The site's delay colours: early from 1 min, on time under 1 min, then 1–3, 3–6 and over 6 min late. */
@Composable
fun deviationColor(min: Double): Color {
    val d = isSystemInDarkTheme()
    return when {
        min <= -1 -> if (d) Color(0xFF63B3ED) else Color(0xFF2B6CB0)
        min < 1 -> if (d) Color(0xFF48BB78) else Color(0xFF2F855A)
        min < 3 -> if (d) Color(0xFFECC94B) else Color(0xFFD69E2E)
        min < 6 -> if (d) Color(0xFFED8936) else Color(0xFFDD6B20)
        else -> if (d) Color(0xFFFC8181) else Color(0xFFC53030)
    }
}

private val HM = DateTimeFormatter.ofPattern("HH:mm")

fun hm(epochS: Long): String = Instant.ofEpochSecond(epochS).atZone(WARSAW).format(HM)
