package mob5824.soundtrail.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Default dark palette tokens (verified by `ThemeContrastTest`). */
private object DefaultColors {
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
    val ember = Color(0xFFFF7A75)
    /** Jellyfin's purple, lightened so pill labels and status text stay >= 5.7:1 on dark cards. */
    val jellyfin = Color(0xFFD8A1F2)
    /** YouTube Music's red, lightened so pill labels and status text stay >= 5.3:1 on dark cards. */
    val youTubeMusic = Color(0xFFFF8888)
}

/**
 * Optional festive Christmas palette (deep evergreen pine surfaces, holly berry primary, warm
 * star gold & snowy mint accents, snow white text — all >= 4.5:1 WCAG AA).
 */
private object ChristmasColors {
    val xmasBackground = Color(0xFF0C1712)
    val xmasSurface = Color(0xFF14241C)
    val xmasElevated = Color(0xFF1C3026)
    val xmasControlTrack = Color(0xFF263E32)
    val xmasBorder = Color(0xFF3E5E4F)
    val xmasOutline = Color(0xFF88AA9A)
    val xmasPrimary = Color(0xFFFF8E8E)
    val xmasPrimaryDark = Color(0xFF4A1C1C)
    val xmasText = Color(0xFFFAF8F2)
    val xmasSecondary = Color(0xFFD0DFD6)
    val xmasMuted = Color(0xFFB2C6BB)
    val xmasCoral = Color(0xFF8BE8B0)
    val xmasLilac = Color(0xFFFFE082)
    val xmasEmber = Color(0xFFFF8E8E)
    val xmasJellyfin = Color(0xFFE0B0FF)
    val xmasYouTubeMusic = Color(0xFFFF8E8E)
}

internal object Palette {
    var christmasEnabled by mutableStateOf(false)

    val background: Color get() = if (christmasEnabled) ChristmasColors.xmasBackground else DefaultColors.background
    val surface: Color get() = if (christmasEnabled) ChristmasColors.xmasSurface else DefaultColors.surface
    val elevated: Color get() = if (christmasEnabled) ChristmasColors.xmasElevated else DefaultColors.elevated
    val controlTrack: Color get() = if (christmasEnabled) ChristmasColors.xmasControlTrack else DefaultColors.controlTrack
    val border: Color get() = if (christmasEnabled) ChristmasColors.xmasBorder else DefaultColors.border
    val outline: Color get() = if (christmasEnabled) ChristmasColors.xmasOutline else DefaultColors.outline
    val primary: Color get() = if (christmasEnabled) ChristmasColors.xmasPrimary else DefaultColors.primary
    val primaryDark: Color get() = if (christmasEnabled) ChristmasColors.xmasPrimaryDark else DefaultColors.primaryDark
    val text: Color get() = if (christmasEnabled) ChristmasColors.xmasText else DefaultColors.text
    val secondary: Color get() = if (christmasEnabled) ChristmasColors.xmasSecondary else DefaultColors.secondary
    val muted: Color get() = if (christmasEnabled) ChristmasColors.xmasMuted else DefaultColors.muted
    val coral: Color get() = if (christmasEnabled) ChristmasColors.xmasCoral else DefaultColors.coral
    val lilac: Color get() = if (christmasEnabled) ChristmasColors.xmasLilac else DefaultColors.lilac
    val ember: Color get() = if (christmasEnabled) ChristmasColors.xmasEmber else DefaultColors.ember
    val jellyfin: Color get() = if (christmasEnabled) ChristmasColors.xmasJellyfin else DefaultColors.jellyfin
    val youTubeMusic: Color get() = if (christmasEnabled) ChristmasColors.xmasYouTubeMusic else DefaultColors.youTubeMusic
}

private fun currentColorScheme() = darkColorScheme(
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
internal fun SoundtrailTheme(
    christmasTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    Palette.christmasEnabled = christmasTheme
    MaterialTheme(colorScheme = currentColorScheme(), typography = type, content = content)
}
