package io.github.wristtunes.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Shapes
import androidx.wear.compose.material3.Typography
import io.github.wristtunes.data.model.AccentColor

object WristTunesPalette {
    val Background = Color(0xFF000000)
    val SurfaceContainerLow = Color(0xFF10151A)
    val SurfaceContainer = Color(0xFF171D24)
    val SurfaceContainerHigh = Color(0xFF212933)
    val Outline = Color(0xFF6B7785)
    val OutlineVariant = Color(0xFF333D49)
    val OnBackground = Color(0xFFF8FAFC)
    val OnSurface = Color(0xFFF3F6FA)
    val OnSurfaceMuted = Color(0xFF9EAAB8)
    val Error = Color(0xFFFF7A7A)
    val ErrorDim = Color(0xFFE05C5C)
    val ErrorContainer = Color(0xFF5C1515)
    val OnError = Color(0xFF3B0707)
    val OnErrorContainer = Color(0xFFFFDADA)

    val SurfaceLow: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerLow
    val Surface: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainer
    val SurfaceElevated: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerHigh
    val Primary: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
    val PrimaryVariant: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primaryDim
    val PrimaryContainer: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primaryContainer
    val OnPrimary: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary
    val OnPrimaryContainer: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimaryContainer
    val Secondary: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.secondary
    val SecondaryContainer: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.secondaryContainer
    val OnSecondary: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSecondary
    val OnSecondaryContainer: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSecondaryContainer
    val Tertiary: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.tertiary
    val TertiaryContainer: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.tertiaryContainer
}

private data class AccentTonalCompanions(
    val secondary: Color,
    val secondaryDim: Color,
    val secondaryContainer: Color,
    val onSecondary: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val tertiaryDim: Color,
    val tertiaryContainer: Color,
    val onTertiary: Color,
    val onTertiaryContainer: Color
)

private fun companionsFor(accent: AccentColor): AccentTonalCompanions = when (accent) {
    AccentColor.AUTUMN_ORANGE -> AccentTonalCompanions(
        secondary = Color(0xFFF3BA8A),
        secondaryDim = Color(0xFFD99E6E),
        secondaryContainer = Color(0xFF422E1D),
        onSecondary = Color(0xFF331E09),
        onSecondaryContainer = Color(0xFFFFE1C6),
        tertiary = Color(0xFF7FD0C8),
        tertiaryDim = Color(0xFF62B3AB),
        tertiaryContainer = Color(0xFF183C38),
        onTertiary = Color(0xFF052825),
        onTertiaryContainer = Color(0xFFC1F2EC)
    )
    AccentColor.CORAL -> AccentTonalCompanions(
        secondary = Color(0xFFF5B29C),
        secondaryDim = Color(0xFFDA9680),
        secondaryContainer = Color(0xFF452820),
        onSecondary = Color(0xFF37160C),
        onSecondaryContainer = Color(0xFFFFDCD0),
        tertiary = Color(0xFF8CC8F0),
        tertiaryDim = Color(0xFF6EAAD2),
        tertiaryContainer = Color(0xFF193549),
        onTertiary = Color(0xFF052438),
        onTertiaryContainer = Color(0xFFCDE9FF)
    )
    AccentColor.EMERALD -> AccentTonalCompanions(
        secondary = Color(0xFFA0E0B7),
        secondaryDim = Color(0xFF82C49B),
        secondaryContainer = Color(0xFF193E28),
        onSecondary = Color(0xFF082D17),
        onSecondaryContainer = Color(0xFFCCF5DA),
        tertiary = Color(0xFF8CD3E8),
        tertiaryDim = Color(0xFF6FB5CA),
        tertiaryContainer = Color(0xFF143A45),
        onTertiary = Color(0xFF042731),
        onTertiaryContainer = Color(0xFFC6EFFB)
    )
    AccentColor.SKY -> AccentTonalCompanions(
        secondary = Color(0xFFA3D6F5),
        secondaryDim = Color(0xFF85B8D8),
        secondaryContainer = Color(0xFF17364A),
        onSecondary = Color(0xFF07263A),
        onSecondaryContainer = Color(0xFFD0ECFF),
        tertiary = Color(0xFFC4B5FD),
        tertiaryDim = Color(0xFFA696E0),
        tertiaryContainer = Color(0xFF2E2650),
        onTertiary = Color(0xFF1F1642),
        onTertiaryContainer = Color(0xFFE5DEFF)
    )
    AccentColor.VIOLET -> AccentTonalCompanions(
        secondary = Color(0xFFD0C2FC),
        secondaryDim = Color(0xFFB3A4E0),
        secondaryContainer = Color(0xFF332854),
        onSecondary = Color(0xFF211740),
        onSecondaryContainer = Color(0xFFECE4FF),
        tertiary = Color(0xFFF5B2D4),
        tertiaryDim = Color(0xFFD894B7),
        tertiaryContainer = Color(0xFF472537),
        onTertiary = Color(0xFF351326),
        onTertiaryContainer = Color(0xFFFFD8EC)
    )
    AccentColor.AQUA -> AccentTonalCompanions(
        secondary = Color(0xFF9DE3DA),
        secondaryDim = Color(0xFF7FC6BD),
        secondaryContainer = Color(0xFF163D39),
        onSecondary = Color(0xFF052C28),
        onSecondaryContainer = Color(0xFFC9F6F0),
        tertiary = Color(0xFF9CC8F7),
        tertiaryDim = Color(0xFF7FAAD9),
        tertiaryContainer = Color(0xFF1B334E),
        onTertiary = Color(0xFF07223F),
        onTertiaryContainer = Color(0xFFD0E7FF)
    )
}

fun watchColorSchemeFor(accent: AccentColor): ColorScheme {
    val companions = companionsFor(accent)
    return ColorScheme(
        primary = Color(accent.primaryArgb),
        primaryDim = Color(accent.primaryVariantArgb),
        primaryContainer = Color(accent.containerArgb),
        onPrimary = Color(accent.onPrimaryArgb),
        onPrimaryContainer = Color(accent.onContainerArgb),
        secondary = companions.secondary,
        secondaryDim = companions.secondaryDim,
        secondaryContainer = companions.secondaryContainer,
        onSecondary = companions.onSecondary,
        onSecondaryContainer = companions.onSecondaryContainer,
        tertiary = companions.tertiary,
        tertiaryDim = companions.tertiaryDim,
        tertiaryContainer = companions.tertiaryContainer,
        onTertiary = companions.onTertiary,
        onTertiaryContainer = companions.onTertiaryContainer,
        surfaceContainerLow = WristTunesPalette.SurfaceContainerLow,
        surfaceContainer = WristTunesPalette.SurfaceContainer,
        surfaceContainerHigh = WristTunesPalette.SurfaceContainerHigh,
        onSurface = WristTunesPalette.OnSurface,
        onSurfaceVariant = WristTunesPalette.OnSurfaceMuted,
        outline = WristTunesPalette.Outline,
        outlineVariant = WristTunesPalette.OutlineVariant,
        background = WristTunesPalette.Background,
        onBackground = WristTunesPalette.OnBackground,
        error = WristTunesPalette.Error,
        errorDim = WristTunesPalette.ErrorDim,
        errorContainer = WristTunesPalette.ErrorContainer,
        onError = WristTunesPalette.OnError,
        onErrorContainer = WristTunesPalette.OnErrorContainer
    )
}

private val DefaultM3Typography = Typography()

private val WristTunesTypography = DefaultM3Typography.copy(
    titleMedium = DefaultM3Typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = DefaultM3Typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = DefaultM3Typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = DefaultM3Typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
)

private val WristTunesShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun WristTunesTheme(
    accentColor: AccentColor = AccentColor.DEFAULT,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = watchColorSchemeFor(accentColor),
        typography = WristTunesTypography,
        shapes = WristTunesShapes,
        content = content
    )
}
