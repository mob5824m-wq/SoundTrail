package mob5824.soundtrail.app.ui

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.MainSources
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Enforces WCAG 2.1 dark-mode readability across [Palette], [MapPalette], and the framework theme
 * so subtle captions, provider pills, input outlines, off-state switches, and map labels never
 * drift back into low-contrast greys or dark-on-dark accents.
 */
class ThemeContrastTest {

    private val themeSource = MainSources.read("ui/Theme.kt")
    private val mapSource = MainSources.read("ui/PinMapView.kt")
    private val themeXml = MainSources.mainDir().resolve("res/values/themes.xml").readText()

    private fun parsePalette(source: String): Map<String, Int> {
        val result = LinkedHashMap<String, Int>()
        Regex("""val\s+([A-Za-z0-9_]+)\s*=\s*Color\(0xFF([0-9A-Fa-f]{6})\)""")
            .findAll(source)
            .forEach { match ->
                result[match.groupValues[1]] = match.groupValues[2].toInt(16)
            }
        return result
    }

    private fun channelToLinear(channel: Int): Double {
        val v = channel / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun relativeLuminance(rgb: Int): Double {
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        return 0.2126 * channelToLinear(r) +
            0.7152 * channelToLinear(g) +
            0.0722 * channelToLinear(b)
    }

    private fun contrastRatio(fg: Int, bg: Int): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun blendOver(fg: Int, alpha: Double, bg: Int): Int {
        val r = (((fg shr 16) and 0xFF) * alpha + ((bg shr 16) and 0xFF) * (1.0 - alpha)).roundToInt()
        val g = (((fg shr 8) and 0xFF) * alpha + ((bg shr 8) and 0xFF) * (1.0 - alpha)).roundToInt()
        val b = ((fg and 0xFF) * alpha + (bg and 0xFF) * (1.0 - alpha)).roundToInt()
        return (r shl 16) or (g shl 8) or b
    }

    @Test fun `every dark-mode text and accent color meets WCAG AA contrast on all app surfaces`() {
        val palette = parsePalette(themeSource)
        val surfaces = listOf("background", "surface", "elevated")
        val foregrounds = listOf(
            "text", "secondary", "muted", "primary", "coral", "lilac", "ember",
            "jellyfin", "youTubeMusic"
        )
        for (bgName in surfaces) {
            val bg = palette[bgName]
            assertNotNull("Missing background color $bgName", bg)
            for (fgName in foregrounds) {
                val fg = palette[fgName]
                assertNotNull("Missing foreground color $fgName", fg)
                val ratio = contrastRatio(fg!!, bg!!)
                assertTrue(
                    "$fgName on $bgName is ${"%.2f".format(ratio)}:1 (must be >= 4.5:1 WCAG AA)",
                    ratio >= 4.5
                )
            }
        }
        val mutedOnElevated = contrastRatio(palette.getValue("muted"), palette.getValue("elevated"))
        assertTrue(
            "muted text on elevated cards should stay comfortably readable (>= 6.0:1), got $mutedOnElevated",
            mutedOnElevated >= 6.0
        )
    }

    @Test fun `provider pills and choice chips keep WCAG AA contrast over tinted backgrounds`() {
        val palette = parsePalette(themeSource)
        val accents = listOf("jellyfin", "youTubeMusic", "primary", "lilac", "coral")
        val bases = listOf("surface", "elevated")
        val alphas = listOf(0.13, 0.18)

        for (accentName in accents) {
            val accent = palette.getValue(accentName)
            for (baseName in bases) {
                val base = palette.getValue(baseName)
                for (alpha in alphas) {
                    val pillBg = blendOver(accent, alpha, base)
                    val ratio = contrastRatio(accent, pillBg)
                    assertTrue(
                        "$accentName on ${alpha * 100}% tinted $baseName is ${"%.2f".format(ratio)}:1 (must be >= 4.5:1)",
                        ratio >= 4.5
                    )
                }
            }
        }
    }

    @Test fun `input borders, switch tracks, and map water labels meet dark-mode contrast targets`() {
        val palette = parsePalette(themeSource)
        val outline = palette.getValue("outline")
        for (bgName in listOf("surface", "elevated", "controlTrack")) {
            val ratio = contrastRatio(outline, palette.getValue(bgName))
            assertTrue(
                "outline on $bgName is ${"%.2f".format(ratio)}:1 (must be >= 3.0:1 WCAG 1.4.11)",
                ratio >= 3.0
            )
        }

        val mapPalette = parsePalette(mapSource)
        val waterRatio = contrastRatio(
            mapPalette.getValue("waterLabel"),
            mapPalette.getValue("waterArea")
        )
        assertTrue(
            "map waterLabel on waterArea is ${"%.2f".format(waterRatio)}:1 (must be >= 4.5:1)",
            waterRatio >= 4.5
        )
    }

    @Test fun `darkColorScheme sets Material3 container roles and themes xml disables OEM force dark`() {
        listOf(
            "surfaceContainerHighest = Palette.controlTrack",
            "outline = Palette.outline",
            "outlineVariant = Palette.border",
            "inversePrimary = Palette.primaryDark"
        ).forEach { expected ->
            assertTrue("Theme.kt must declare $expected", themeSource.contains(expected))
        }
        assertTrue(
            "themes.xml must disable android:forceDarkAllowed so OEM dark mode does not invert dark surfaces",
            themeXml.contains("android:forceDarkAllowed") && themeXml.contains(">false<")
        )
    }

    @Test fun `all optional app theme palettes meet WCAG AA contrast on all surfaces`() {
        val palette = parsePalette(themeSource)
        val prefixes = listOf("xmas", "autumn", "ocean")
        val surfaceSuffixes = listOf("Background", "Surface", "Elevated")
        val fgSuffixes = listOf(
            "Text", "Secondary", "Muted", "Primary", "Coral",
            "Lilac", "Ember", "Jellyfin", "YouTubeMusic"
        )
        for (prefix in prefixes) {
            for (bgSuffix in surfaceSuffixes) {
                val bgName = "$prefix$bgSuffix"
                val bg = palette.getValue(bgName)
                for (fgSuffix in fgSuffixes) {
                    val fgName = "$prefix$fgSuffix"
                    val fg = palette.getValue(fgName)
                    val ratio = contrastRatio(fg, bg)
                    assertTrue(
                        "$fgName on $bgName is ${"%.2f".format(ratio)}:1 (must be >= 4.5:1 WCAG AA)",
                        ratio >= 4.5
                    )
                }
            }
        }
    }
}
