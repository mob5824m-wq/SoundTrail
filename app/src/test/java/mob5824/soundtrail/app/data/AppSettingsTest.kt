package mob5824.soundtrail.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.MainSources
import mob5824.soundtrail.app.integrations.MusicProvider

class AppSettingsTest {

    @Test fun `default search provider falls back to YouTube Music for blank or unknown values`() {
        assertEquals(MusicProvider.YOUTUBE_MUSIC, AppSettingsPolicy.parseSearchProvider(null))
        assertEquals(MusicProvider.YOUTUBE_MUSIC, AppSettingsPolicy.parseSearchProvider(""))
        assertEquals(MusicProvider.YOUTUBE_MUSIC, AppSettingsPolicy.parseSearchProvider("spotify"))
        assertEquals(MusicProvider.JELLYFIN, AppSettingsPolicy.parseSearchProvider("JELLYFIN"))
        assertEquals(MusicProvider.JELLYFIN, AppSettingsPolicy.parseSearchProvider(" jellyfin "))
        assertEquals(
            MusicProvider.YOUTUBE_MUSIC,
            AppSettingsPolicy.parseSearchProvider("youtube_music")
        )
    }

    @Test fun `preferred YouTube stream client normalizes known player keys and rejects web-only clients`() {
        assertEquals("auto", AppSettingsPolicy.normalizeYouTubeClient(null))
        assertEquals("auto", AppSettingsPolicy.normalizeYouTubeClient(""))
        assertEquals("auto", AppSettingsPolicy.normalizeYouTubeClient("WEB_REMIX"))
        assertEquals("auto", AppSettingsPolicy.normalizeYouTubeClient("WEB"))
        assertEquals("VISIONOS", AppSettingsPolicy.normalizeYouTubeClient("visionos"))
        assertEquals("IOS_PRODUCER", AppSettingsPolicy.normalizeYouTubeClient(" ios_producer "))
        assertEquals("ANDROID_MUSIC", AppSettingsPolicy.normalizeYouTubeClient("ANDROID_MUSIC"))
        assertEquals("IOS", AppSettingsPolicy.normalizeYouTubeClient("ios"))
        assertEquals("TVHTML5_SIMPLY", AppSettingsPolicy.normalizeYouTubeClient("tvhtml5_simply"))
        assertEquals("Automatic", AppSettingsPolicy.youTubeClientOption("unknown").label)
    }

    @Test fun `parseHomePlace validates coordinates, defaults label and radius, and clamps bounds`() {
        assertEquals(null, AppSettingsPolicy.parseHomePlace(null, "-73.99", "Home", "150"))
        assertEquals(null, AppSettingsPolicy.parseHomePlace("95.0", "-73.99", "Home", "150"))
        assertEquals(null, AppSettingsPolicy.parseHomePlace("not-a-number", "0.0", "Home", "150"))

        val parsed = AppSettingsPolicy.parseHomePlace(" 40.7500 ", " -73.9900 ", "  ", null)
        assertTrue(parsed != null && parsed.isValid)
        assertEquals("Home", parsed!!.label)
        assertEquals(150.0, parsed.radiusMeters, 0.001)

        val clampedSmall = AppSettingsPolicy.parseHomePlace("40.75", "-73.99", "Loft", "5")
        assertEquals(20.0, clampedSmall!!.radiusMeters, 0.001)
        assertEquals("Loft", clampedSmall.label)

        val clampedLarge = AppSettingsPolicy.parseHomePlace("40.75", "-73.99", "Farm", "9999")
        assertEquals(2000.0, clampedLarge!!.radiusMeters, 0.001)
    }

    @Test fun `Christmas theme auto-prompt only fires in December when not yet answered or themed`() {
        assertTrue(AppSettingsPolicy.shouldPromptChristmasTheme(false, null, 12))
        assertFalse(AppSettingsPolicy.shouldPromptChristmasTheme(false, null, 11))
        assertFalse(AppSettingsPolicy.shouldPromptChristmasTheme(false, null, 1))
        assertFalse(AppSettingsPolicy.shouldPromptChristmasTheme(true, null, 12))
        assertFalse(AppSettingsPolicy.shouldPromptChristmasTheme(false, "ocean", 12))
    }

    @Test fun `first-install runtime permissions include location, mic, and notifications on Android 13+`() {
        val pre33 = AppSettingsPolicy.firstInstallRuntimePermissions(32)
        assertTrue(pre33.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertTrue(pre33.contains("android.permission.ACCESS_COARSE_LOCATION"))
        assertTrue(pre33.contains("android.permission.RECORD_AUDIO"))
        assertFalse(pre33.contains("android.permission.POST_NOTIFICATIONS"))

        val api33 = AppSettingsPolicy.firstInstallRuntimePermissions(33)
        assertTrue(api33.contains("android.permission.POST_NOTIFICATIONS"))
    }

    @Test fun `app settings reuse soundtrail_settings so no new file enters backup rules`() {
        assertEquals("soundtrail_settings", AppSettingsPolicy.SETTINGS_PREFS)
        assertFalse("online lyrics must default to off", AppSettingsPolicy.DEFAULT_ONLINE_LYRICS_ENABLED)
        val source = MainSources.read("data/AppSettings.kt")
        assertTrue(source.contains("AppSettingsPolicy.SETTINGS_PREFS"))
        assertFalse(source.contains("soundtrail_pins"))
        assertFalse(source.contains("soundtrail_playlists"))
        assertFalse(source.contains("soundtrail_automations"))
    }

    @Test fun `every tab header exposes the top-right Settings icon and opens the unified Settings screen`() {
        val elements = MainSources.read("ui/Elements.kt")
        val app = MainSources.read("ui/SoundtrailApp.kt")
        val settings = MainSources.read("ui/SettingsScreen.kt")

        assertTrue(
            "BrandHeader must read LocalOpenSettings so every tab gets the top-right Settings action",
            elements.contains("val openSettings = LocalOpenSettings.current") &&
                elements.contains("Icons.Rounded.Settings") &&
                elements.contains("contentDescription = \"Settings\"")
        )
        assertTrue(
            "SoundtrailApp must provide LocalOpenSettings and render SettingsScreen without Connect or Mood tabs",
            app.contains("LocalOpenSettings provides openSettingsAction") &&
                app.contains("SettingsScreen(") &&
                !app.contains("Tab.CONNECT") &&
                !app.contains("Tab.MOOD")
        )
        assertFalse(
            "ConnectionsScreen tab should be removed once consolidated into SettingsScreen",
            MainSources.read("ui/MusicScreens.kt").contains("fun ConnectionsScreen(")
        )

        listOf(
            "AlbumCoversSettingsCard(",
            "LyricsSettingsCard(",
            "DefaultSearchSourceCard(",
            "SleepTimerSettingsCard(",
            "OfflineAudioSettingsCard(",
            "YouTubeMusicSettingsCard(",
            "JellyfinSettingsCard(",
            "ListenBrainzSettingsCard(",
            "TasteCard(",
            "VoiceSettingsCard(",
            "HomeSettingsCard(",
            "LocationSettingsCard(",
            "PinArrivalSettingsCard(",
            "WatchCard(",
            "AutomationsSettingsCard(",
            "CloudSyncSettingsCard(",
            "BackupSettingsCard(",
            "PlayHistorySettingsCard(",
            "PrivacySummaryCard("
        ).forEach { card ->
            assertTrue("SettingsScreen must include $card", settings.contains(card))
        }
    }
}
