package io.github.wristtunes.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme

object WristTunesPalette {
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF161D24)
    val SurfaceElevated = Color(0xFF1F2A33)
    val Primary = Color(0xFF2DD4BF)
    val PrimaryVariant = Color(0xFF14B8A6)
    val Secondary = Color(0xFFFBBF24)
    val SecondaryVariant = Color(0xFFF59E0B)
    val OnPrimary = Color(0xFF042F2E)
    val OnSecondary = Color(0xFF291700)
    val OnBackground = Color(0xFFF8FAFC)
    val OnSurface = Color(0xFFF1F5F9)
    val OnSurfaceMuted = Color(0xFF94A3B8)
    val Error = Color(0xFFF87171)
    val OnError = Color(0xFF2A0606)
}

private val DarkWatchColors = Colors(
    primary = WristTunesPalette.Primary,
    primaryVariant = WristTunesPalette.PrimaryVariant,
    secondary = WristTunesPalette.Secondary,
    secondaryVariant = WristTunesPalette.SecondaryVariant,
    background = WristTunesPalette.Background,
    surface = WristTunesPalette.Surface,
    error = WristTunesPalette.Error,
    onPrimary = WristTunesPalette.OnPrimary,
    onSecondary = WristTunesPalette.OnSecondary,
    onBackground = WristTunesPalette.OnBackground,
    onSurface = WristTunesPalette.OnSurface,
    onSurfaceVariant = WristTunesPalette.OnSurfaceMuted,
    onError = WristTunesPalette.OnError
)

@Composable
fun WristTunesTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colors = DarkWatchColors,
        content = content
    )
}
