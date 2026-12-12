package tech.egrie.soundtrail.data

import android.content.Context
import tech.egrie.soundtrail.integrations.CoverArtPolicy
import tech.egrie.soundtrail.integrations.MusicProvider

/**
 * Pure policy for app-wide preferences surfaced in the unified Settings screen.
 *
 * Preferences share the existing `soundtrail_settings` file so no new file enters the backup
 * allowlist rules.
 */
internal object AppSettingsPolicy {
    const val SETTINGS_PREFS = CoverArtPolicy.SETTINGS_PREFS
    const val PREF_SPEAK_REPLIES = "speak_replies"
    const val PREF_SEARCH_PROVIDER = "default_search_provider"
    const val DEFAULT_SPEAK_REPLIES = true
    const val DEFAULT_YOUTUBE_CLIENT = "auto"

    data class YouTubeClientOption(
        val key: String,
        val label: String,
        val summary: String
    )

    val youTubeClientOptions: List<YouTubeClientOption> = listOf(
        YouTubeClientOption(
            key = "auto",
            label = "Automatic",
            summary = "Tries direct unauthenticated clients in order with fallback."
        ),
        YouTubeClientOption(
            key = "VISIONOS",
            label = "visionOS",
            summary = "Tries the visionOS InnerTube player first, then falls back."
        ),
        YouTubeClientOption(
            key = "IOS_PRODUCER",
            label = "iOS Producer",
            summary = "Tries iOS Producer first (good coverage for family-safe tracks)."
        ),
        YouTubeClientOption(
            key = "ANDROID_MUSIC",
            label = "Android Music",
            summary = "Tries the native YouTube Music player first, then falls back."
        ),
        YouTubeClientOption(
            key = "IOS",
            label = "iOS",
            summary = "Tries the iOS player first, then falls back."
        ),
        YouTubeClientOption(
            key = "TVHTML5_SIMPLY",
            label = "TV",
            summary = "Tries the lightweight TV client first, then falls back."
        )
    )

    fun parseSearchProvider(raw: String?): MusicProvider {
        val clean = raw?.trim().orEmpty()
        return MusicProvider.entries.firstOrNull {
            it.name.equals(clean, ignoreCase = true)
        } ?: MusicProvider.YOUTUBE_MUSIC
    }

    fun normalizeYouTubeClient(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        return youTubeClientOptions.firstOrNull {
            it.key.equals(clean, ignoreCase = true)
        }?.key ?: DEFAULT_YOUTUBE_CLIENT
    }

    fun youTubeClientOption(raw: String?): YouTubeClientOption {
        val key = normalizeYouTubeClient(raw)
        return youTubeClientOptions.first { it.key == key }
    }
}

/** Persists app-wide UI and playback preferences in `soundtrail_settings`. */
internal class AppSettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(AppSettingsPolicy.SETTINGS_PREFS, Context.MODE_PRIVATE)

    var speakReplies: Boolean
        get() = prefs.getBoolean(
            AppSettingsPolicy.PREF_SPEAK_REPLIES,
            AppSettingsPolicy.DEFAULT_SPEAK_REPLIES
        )
        set(value) {
            prefs.edit().putBoolean(AppSettingsPolicy.PREF_SPEAK_REPLIES, value).apply()
        }

    var searchProvider: MusicProvider
        get() = AppSettingsPolicy.parseSearchProvider(
            prefs.getString(AppSettingsPolicy.PREF_SEARCH_PROVIDER, null)
        )
        set(value) {
            prefs.edit().putString(AppSettingsPolicy.PREF_SEARCH_PROVIDER, value.name).apply()
        }
}
