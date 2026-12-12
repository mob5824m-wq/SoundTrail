package tech.egrie.soundtrail.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.egrie.soundtrail.MainSources
import tech.egrie.soundtrail.integrations.MusicProvider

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

    @Test fun `app settings reuse soundtrail_settings so no new file enters backup rules`() {
        assertEquals("soundtrail_settings", AppSettingsPolicy.SETTINGS_PREFS)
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
            "SoundtrailApp must provide LocalOpenSettings and render SettingsScreen without a separate Connect tab",
            app.contains("LocalOpenSettings provides openSettingsAction") &&
                app.contains("SettingsScreen(") &&
                !app.contains("Tab.CONNECT")
        )
        assertFalse(
            "ConnectionsScreen tab should be removed once consolidated into SettingsScreen",
            MainSources.read("ui/MusicScreens.kt").contains("fun ConnectionsScreen(")
        )

        listOf(
            "AlbumCoversSettingsCard(",
            "DefaultSearchSourceCard(",
            "SleepTimerSettingsCard(",
            "OfflineAudioSettingsCard(",
            "YouTubeMusicSettingsCard(",
            "JellyfinSettingsCard(",
            "ListenBrainzSettingsCard(",
            "TasteCard(",
            "MoodTagLookupCard(",
            "MoodReadingCard(",
            "VoiceSettingsCard(",
            "LocationSettingsCard(",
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
