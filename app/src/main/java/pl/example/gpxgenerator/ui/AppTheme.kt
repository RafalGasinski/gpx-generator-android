package pl.example.gpxgenerator.ui

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

enum class ThemeMode(val label: String) {
    SYSTEM("Systemowy"), LIGHT("Jasny"), DARK("Ciemny")
}

val LocalAppDarkTheme = staticCompositionLocalOf { false }

/** Preferences survive process restarts; switching only recomposes the current screen. */
@Composable
fun AppTheme(context: Context, onDarkThemeChanged: (Boolean) -> Unit,
             content: @Composable (ThemeMode, (ThemeMode) -> Unit) -> Unit) {
    val settings = remember(context) { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    var mode by remember(settings) {
        mutableStateOf(ThemeMode.entries.firstOrNull { it.name == settings.getString("theme_mode", null) } ?: ThemeMode.SYSTEM)
    }
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    LaunchedEffect(dark) { onDarkThemeChanged(dark) }
    CompositionLocalProvider(LocalAppDarkTheme provides dark) {
        MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
            content(mode) { selected ->
                mode = selected
                settings.edit().putString("theme_mode", selected.name).apply()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeSelector(mode: ThemeMode, onModeChanged: (ThemeMode) -> Unit) {
    Column {
        Text("Wygląd", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { option ->
                FilterChip(selected = mode == option, onClick = { onModeChanged(option) },
                    label = { Text(option.label) })
            }
        }
    }
}
