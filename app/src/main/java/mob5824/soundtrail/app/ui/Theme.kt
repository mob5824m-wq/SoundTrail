package mob5824.soundtrail.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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

/** Selectable color themes in Settings, all verified against WCAG AA contrast. */
internal enum class AppTheme(val key: String, val label: String, val summary: String) {
    DEFAULT("default", "Default Mint", "Signature dark slate with lime-mint highlights."),
    CHRISTMAS("christmas", "Christmas", "Evergreen pine, holly berry red, and warm star gold."),
    AUTUMN("autumn", "Autumn Warm", "Deep espresso bark with amber pumpkin and soft gold."),
    OCEAN("ocean", "Ocean Midnight", "Deep midnight navy with seafoam cyan and coral.");

    companion object {
        fun fromKey(raw: String?): AppTheme {
            val clean = raw?.trim().orEmpty()
            return entries.firstOrNull { it.key.equals(clean, ignoreCase = true) } ?: DEFAULT
        }
    }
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

/** Optional warm Autumn palette (verified >= 4.5:1 WCAG AA across all surfaces). */
private object AutumnColors {
    val autumnBackground = Color(0xFF16110E)
    val autumnSurface = Color(0xFF221A15)
    val autumnElevated = Color(0xFF2E231C)
    val autumnControlTrack = Color(0xFF3A2D24)
    val autumnBorder = Color(0xFF5B4739)
    val autumnOutline = Color(0xFFA88E7B)
    val autumnPrimary = Color(0xFFFFB86C)
    val autumnPrimaryDark = Color(0xFF4A2E14)
    val autumnText = Color(0xFFFBF6F0)
    val autumnSecondary = Color(0xFFDDD0C4)
    val autumnMuted = Color(0xFFBCA99A)
    val autumnCoral = Color(0xFFFF9E8A)
    val autumnLilac = Color(0xFFF4D58D)
    val autumnEmber = Color(0xFFFF8A7A)
    val autumnJellyfin = Color(0xFFE2AEFF)
    val autumnYouTubeMusic = Color(0xFFFF9488)
}

/** Optional Ocean Midnight palette (verified >= 4.5:1 WCAG AA across all surfaces). */
private object OceanColors {
    val oceanBackground = Color(0xFF0B1320)
    val oceanSurface = Color(0xFF121E30)
    val oceanElevated = Color(0xFF1A2B42)
    val oceanControlTrack = Color(0xFF233854)
    val oceanBorder = Color(0xFF3C5678)
    val oceanOutline = Color(0xFF82A0C4)
    val oceanPrimary = Color(0xFF6FFFE9)
    val oceanPrimaryDark = Color(0xFF154442)
    val oceanText = Color(0xFFF2F7FC)
    val oceanSecondary = Color(0xFFC6D8EC)
    val oceanMuted = Color(0xFFA3BCD6)
    val oceanCoral = Color(0xFFFFA69E)
    val oceanLilac = Color(0xFFB8C5FF)
    val oceanEmber = Color(0xFFFF8B8B)
    val oceanJellyfin = Color(0xFFDCB0FF)
    val oceanYouTubeMusic = Color(0xFFFF9292)
}

internal object Palette {
    var activeTheme by mutableStateOf(AppTheme.DEFAULT)
    val christmasEnabled: Boolean get() = activeTheme == AppTheme.CHRISTMAS

    val background: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.background
        AppTheme.CHRISTMAS -> ChristmasColors.xmasBackground
        AppTheme.AUTUMN -> AutumnColors.autumnBackground
        AppTheme.OCEAN -> OceanColors.oceanBackground
    }
    val surface: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.surface
        AppTheme.CHRISTMAS -> ChristmasColors.xmasSurface
        AppTheme.AUTUMN -> AutumnColors.autumnSurface
        AppTheme.OCEAN -> OceanColors.oceanSurface
    }
    val elevated: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.elevated
        AppTheme.CHRISTMAS -> ChristmasColors.xmasElevated
        AppTheme.AUTUMN -> AutumnColors.autumnElevated
        AppTheme.OCEAN -> OceanColors.oceanElevated
    }
    val controlTrack: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.controlTrack
        AppTheme.CHRISTMAS -> ChristmasColors.xmasControlTrack
        AppTheme.AUTUMN -> AutumnColors.autumnControlTrack
        AppTheme.OCEAN -> OceanColors.oceanControlTrack
    }
    val border: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.border
        AppTheme.CHRISTMAS -> ChristmasColors.xmasBorder
        AppTheme.AUTUMN -> AutumnColors.autumnBorder
        AppTheme.OCEAN -> OceanColors.oceanBorder
    }
    val outline: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.outline
        AppTheme.CHRISTMAS -> ChristmasColors.xmasOutline
        AppTheme.AUTUMN -> AutumnColors.autumnOutline
        AppTheme.OCEAN -> OceanColors.oceanOutline
    }
    val primary: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.primary
        AppTheme.CHRISTMAS -> ChristmasColors.xmasPrimary
        AppTheme.AUTUMN -> AutumnColors.autumnPrimary
        AppTheme.OCEAN -> OceanColors.oceanPrimary
    }
    val primaryDark: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.primaryDark
        AppTheme.CHRISTMAS -> ChristmasColors.xmasPrimaryDark
        AppTheme.AUTUMN -> AutumnColors.autumnPrimaryDark
        AppTheme.OCEAN -> OceanColors.oceanPrimaryDark
    }
    val text: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.text
        AppTheme.CHRISTMAS -> ChristmasColors.xmasText
        AppTheme.AUTUMN -> AutumnColors.autumnText
        AppTheme.OCEAN -> OceanColors.oceanText
    }
    val secondary: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.secondary
        AppTheme.CHRISTMAS -> ChristmasColors.xmasSecondary
        AppTheme.AUTUMN -> AutumnColors.autumnSecondary
        AppTheme.OCEAN -> OceanColors.oceanSecondary
    }
    val muted: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.muted
        AppTheme.CHRISTMAS -> ChristmasColors.xmasMuted
        AppTheme.AUTUMN -> AutumnColors.autumnMuted
        AppTheme.OCEAN -> OceanColors.oceanMuted
    }
    val coral: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.coral
        AppTheme.CHRISTMAS -> ChristmasColors.xmasCoral
        AppTheme.AUTUMN -> AutumnColors.autumnCoral
        AppTheme.OCEAN -> OceanColors.oceanCoral
    }
    val lilac: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.lilac
        AppTheme.CHRISTMAS -> ChristmasColors.xmasLilac
        AppTheme.AUTUMN -> AutumnColors.autumnLilac
        AppTheme.OCEAN -> OceanColors.oceanLilac
    }
    val ember: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.ember
        AppTheme.CHRISTMAS -> ChristmasColors.xmasEmber
        AppTheme.AUTUMN -> AutumnColors.autumnEmber
        AppTheme.OCEAN -> OceanColors.oceanEmber
    }
    val jellyfin: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.jellyfin
        AppTheme.CHRISTMAS -> ChristmasColors.xmasJellyfin
        AppTheme.AUTUMN -> AutumnColors.autumnJellyfin
        AppTheme.OCEAN -> OceanColors.oceanJellyfin
    }
    val youTubeMusic: Color get() = when (activeTheme) {
        AppTheme.DEFAULT -> DefaultColors.youTubeMusic
        AppTheme.CHRISTMAS -> ChristmasColors.xmasYouTubeMusic
        AppTheme.AUTUMN -> AutumnColors.autumnYouTubeMusic
        AppTheme.OCEAN -> OceanColors.oceanYouTubeMusic
    }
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
    appTheme: AppTheme = AppTheme.DEFAULT,
    content: @Composable () -> Unit
) {
    Palette.activeTheme = appTheme
    MaterialTheme(colorScheme = currentColorScheme(), typography = type, content = content)
}

/**
 * Subtle non-interactive snowfall overlay drawn on a pure Compose Canvas when the Christmas theme
 * and snowfall accent are enabled. Never intercepts touch events.
 */
@Composable
internal fun SnowfallOverlay(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    flakeCount: Int = 26
) {
    if (!enabled) return
    val transition = rememberInfiniteTransition(label = "snowfall")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "snow_progress"
    )
    Canvas(modifier = modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val snowColor = Palette.text
        for (i in 0 until flakeCount) {
            val seedX = ((i * 37 + 13) % 100) / 100f
            val seedY = ((i * 53 + 7) % 100) / 100f
            val speed = 0.65f + (i % 4) * 0.25f
            val radius = (1.6f + (i % 3) * 0.9f) * density
            val drift = kotlin.math.sin((progress * 6.28318f + i * 0.7f).toDouble()).toFloat() * 12f * density
            val x = ((seedX * size.width + drift) % size.width + size.width) % size.width
            val y = ((seedY + progress * speed) % 1f) * size.height
            val alpha = 0.16f + (i % 3) * 0.08f
            drawCircle(
                color = snowColor.copy(alpha = alpha),
                radius = radius,
                center = Offset(x, y)
            )
        }
    }
}
