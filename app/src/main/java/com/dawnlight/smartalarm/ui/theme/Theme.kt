package com.dawnlight.smartalarm.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import com.dawnlight.smartalarm.sleep.SleepStage

/** "Night to dawn" palette: OLED-black base, lavender night accents, warm sunrise primary. */
object Dawn {
    val Night = Color(0xFF06070F)
    val Surface = Color(0xFF14172E)
    val SurfaceLow = Color(0xFF0E1023)
    val SurfaceHigh = Color(0xFF1E2246)
    val Sunrise = Color(0xFFFFB37A)
    val SunriseDeep = Color(0xFFFF7E8A)
    val Lavender = Color(0xFFB9A8FF)
    val Aqua = Color(0xFF7FD8E6)
    val Indigo = Color(0xFF4C5BD4)
    val Text = Color(0xFFECEAF6)
    val TextDim = Color(0xFFA5A3BF)

    fun stageColor(stage: SleepStage): Color = when (stage) {
        SleepStage.WAKE -> Sunrise
        SleepStage.LIGHT -> Aqua
        SleepStage.REM -> Lavender
        SleepStage.DEEP -> Indigo
    }
}

private val DawnColors = ColorScheme(
    primary = Dawn.Sunrise,
    primaryDim = Color(0xFFE59A63),
    primaryContainer = Color(0xFF3D2A4C),
    onPrimary = Color(0xFF2B1300),
    onPrimaryContainer = Color(0xFFFFDCC6),
    secondary = Dawn.Lavender,
    secondaryDim = Color(0xFF9C8CE6),
    secondaryContainer = Color(0xFF2B2656),
    onSecondary = Color(0xFF1C1446),
    onSecondaryContainer = Color(0xFFE6DEFF),
    tertiary = Dawn.Aqua,
    tertiaryDim = Color(0xFF63BCCB),
    tertiaryContainer = Color(0xFF123D45),
    onTertiary = Color(0xFF00363E),
    onTertiaryContainer = Color(0xFFC6F3FA),
    surfaceContainerLow = Dawn.SurfaceLow,
    surfaceContainer = Dawn.Surface,
    surfaceContainerHigh = Dawn.SurfaceHigh,
    onSurface = Dawn.Text,
    onSurfaceVariant = Dawn.TextDim,
    outline = Color(0xFF5A5880),
    outlineVariant = Color(0xFF34325A),
    background = Dawn.Night,
    onBackground = Dawn.Text,
)

@Composable
fun DawnlightTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DawnColors, content = content)
}
