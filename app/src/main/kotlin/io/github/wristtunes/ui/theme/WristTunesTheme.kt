package io.github.wristtunes.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme
import io.github.wristtunes.data.model.AccentColor

object WristTunesPalette {
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF161D24)
    val SurfaceElevated = Color(0xFF1F2A33)
    val Primary: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colors.primary
    val PrimaryVariant: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colors.primaryVariant
    val Secondary: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colors.secondary
    val SecondaryVariant: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colors.secondaryVariant
    val OnPrimary: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colors.onPrimary
    val OnSecondary: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colors.onSecondary
    val OnBackground = Color(0xFFF8FAFC)
    val OnSurface = Color(0xFFF1F5F9)
    val OnSurfaceMuted = Color(0xFF94A3B8)
    val Error = Color(0xFFF87171)
    val OnError = Color(0xFF2A0606)
}

fun watchColorsFor(accent: AccentColor): Colors {
    val primary = Color(accent.primaryArgb)
    val primaryVariant = Color(accent.primaryVariantArgb)
    val onPrimary = Color(accent.onPrimaryArgb)
    return Colors(
        primary = primary,
        primaryVariant = primaryVariant,
        secondary = primary,
        secondaryVariant = primaryVariant,
        background = WristTunesPalette.Background,
        surface = WristTunesPalette.Surface,
        error = WristTunesPalette.Error,
        onPrimary = onPrimary,
        onSecondary = onPrimary,
        onBackground = WristTunesPalette.OnBackground,
        onSurface = WristTunesPalette.OnSurface,
        onSurfaceVariant = WristTunesPalette.OnSurfaceMuted,
        onError = WristTunesPalette.OnError
    )
}

@Composable
fun WristTunesTheme(
    accentColor: AccentColor = AccentColor.DEFAULT,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colors = watchColorsFor(accentColor),
        content = content
    )
}
