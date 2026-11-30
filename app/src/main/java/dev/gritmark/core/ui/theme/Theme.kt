package dev.gritmark.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import dev.gritmark.core.settings.ThemeMode

private val Ember = Color(0xFFFF6B2C)
private val EmberDeep = Color(0xFFB83E00)
private val Slate = Color(0xFF2B6F8A)
private val Moss = Color(0xFF4E7D3A)

private val Dark = darkColorScheme(
    primary = Ember,
    onPrimary = Color(0xFF3A1100),
    primaryContainer = Color(0xFF5C2200),
    onPrimaryContainer = Color(0xFFFFDBCC),
    secondary = Color(0xFF8CCDE8),
    secondaryContainer = Color(0xFF1E4D60),
    tertiary = Color(0xFFA6D58C),
    tertiaryContainer = Color(0xFF2F4F22),
    background = Color(0xFF151413),
    surface = Color(0xFF151413),
    surfaceContainer = Color(0xFF221F1D),
    surfaceContainerHigh = Color(0xFF2B2826),
)

private val Light = lightColorScheme(
    primary = EmberDeep,
    primaryContainer = Color(0xFFFFDBCC),
    onPrimaryContainer = Color(0xFF3A1100),
    secondary = Slate,
    secondaryContainer = Color(0xFFC3E8F8),
    tertiary = Moss,
    tertiaryContainer = Color(0xFFC8EFB0),
    background = Color(0xFFFFFBF8),
    surface = Color(0xFFFFFBF8),
)

@Composable
fun GritmarkTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
