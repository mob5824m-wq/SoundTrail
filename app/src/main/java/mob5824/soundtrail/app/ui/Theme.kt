package mob5824.soundtrail.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

internal object Palette {
    val background = Color(0xFF101114)
    val surface = Color(0xFF1B1D22)
    val elevated = Color(0xFF24272D)
    val controlTrack = Color(0xFF2D3139)
    val border = Color(0xFF4A505A)
    /** High-visibility border and off-state switch thumb (>= 3.9:1 on dark surfaces). */
    val outline = Color(0xFF868E9A)
    val primary = Color(0xFFD9F67A)
    val primaryDark = Color(0xFF303D19)
    val text = Color(0xFFF7F7F4)
    val secondary = Color(0xFFC9CDCC)
    /** Subdued caption color tuned to stay >= 6.3:1 (WCAG AA+) even on elevated cards. */
    val muted = Color(0xFFA4AAA8)
    val coral = Color(0xFFFFB69A)
    val lilac = Color(0xFFCFC0FC)

    /**
     * A warm accent for the reading's own bars (energy, tempo).
     *
     * This used to be a streaming service's brand red. The services are gone, and with them every
     * brand colour but one; the accent stays because the mood card still wants a second hue next
     * to the primary, and nothing about it says whose app it came from.
     */
    val ember = Color(0xFFFF7A75)

    /** Jellyfin's purple, lightened so pill labels and status text stay >= 5.7:1 on dark cards. */
    val jellyfin = Color(0xFFD8A1F2)
    /** YouTube Music's red, lightened so pill labels and status text stay >= 5.3:1 on dark cards. */
    val youTubeMusic = Color(0xFFFF8888)
}

private val colors = darkColorScheme(
    primary = Palette.primary,
    onPrimary = Palette.background,
    primaryContainer = Palette.primaryDark,
    onPrimaryContainer = Palette.primary,
    secondary = Palette.lilac,
    onSecondary = Palette.background,
    secondaryContainer = Palette.elevated,
    onSecondaryContainer = Palette.text,
    tertiary = Palette.coral,
    onTertiary = Palette.background,
    background = Palette.background,
    onBackground = Palette.text,
    surface = Palette.surface,
    onSurface = Palette.text,
    surfaceVariant = Palette.elevated,
    onSurfaceVariant = Palette.secondary,
    surfaceContainerLowest = Palette.background,
    surfaceContainerLow = Palette.surface,
    surfaceContainer = Palette.elevated,
    surfaceContainerHigh = Palette.elevated,
    surfaceContainerHighest = Palette.controlTrack,
    outline = Palette.outline,
    outlineVariant = Palette.border,
    inverseSurface = Palette.text,
    inverseOnSurface = Palette.background,
    inversePrimary = Palette.primaryDark,
    error = Palette.coral,
    onError = Palette.background,
    errorContainer = Color(0xFF4A2520),
    onErrorContainer = Palette.coral
)

private val type = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 46.sp, lineHeight = 49.sp, letterSpacing = (-1.7f).sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 39.sp, letterSpacing = (-1.0f).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 27.sp, lineHeight = 32.sp, letterSpacing = (-0.7f).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 29.sp, letterSpacing = (-0.4f).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.5.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, lineHeight = 17.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, lineHeight = 16.sp)
)

@Composable
internal fun SoundtrailTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = type, content = content)
}
