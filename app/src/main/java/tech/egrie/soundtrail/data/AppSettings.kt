package tech.egrie.soundtrail.data

import android.content.Context
import tech.egrie.soundtrail.automation.HomePlace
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
    const val PREF_PIN_ARRIVAL_ALERTS = "pin_arrival_alerts"
    const val PREF_HOME_LAT = "home_lat"
    const val PREF_HOME_LON = "home_lon"
    const val PREF_HOME_LABEL = "home_label"
    const val PREF_HOME_RADIUS_M = "home_radius_m"
    const val PREF_TIME_RULES_ONLY_AT_HOME = "time_rules_only_at_home"
    const val DEFAULT_SPEAK_REPLIES = true
    const val DEFAULT_PIN_ARRIVAL_ALERTS = true
    const val DEFAULT_TIME_RULES_ONLY_AT_HOME = false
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

    fun parseHomePlace(
        latRaw: String?,
        lonRaw: String?,
        labelRaw: String?,
        radiusRaw: String?
    ): HomePlace? {
        val lat = latRaw?.trim()?.toDoubleOrNull() ?: return null
        val lon = lonRaw?.trim()?.toDoubleOrNull() ?: return null
        val point = GeoPoint(lat, lon)
        if (!point.isValid()) return null
        val radius = radiusRaw?.trim()?.toDoubleOrNull()
            ?.takeIf { it.isFinite() }
            ?.coerceIn(HomePlace.MIN_RADIUS_METERS, HomePlace.MAX_RADIUS_METERS)
            ?: HomePlace.DEFAULT_RADIUS_METERS
        val label = labelRaw?.trim()?.takeIf { it.isNotEmpty() }?.take(80)
            ?: HomePlace.DEFAULT_LABEL
        return HomePlace(point = point, label = label, radiusMeters = radius)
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

    var pinArrivalAlerts: Boolean
        get() = prefs.getBoolean(
            AppSettingsPolicy.PREF_PIN_ARRIVAL_ALERTS,
            AppSettingsPolicy.DEFAULT_PIN_ARRIVAL_ALERTS
        )
        set(value) {
            prefs.edit().putBoolean(AppSettingsPolicy.PREF_PIN_ARRIVAL_ALERTS, value).apply()
        }

    var homePlace: HomePlace?
        get() = AppSettingsPolicy.parseHomePlace(
            latRaw = prefs.getString(AppSettingsPolicy.PREF_HOME_LAT, null),
            lonRaw = prefs.getString(AppSettingsPolicy.PREF_HOME_LON, null),
            labelRaw = prefs.getString(AppSettingsPolicy.PREF_HOME_LABEL, null),
            radiusRaw = prefs.getString(AppSettingsPolicy.PREF_HOME_RADIUS_M, null)
        )
        set(value) {
            val editor = prefs.edit()
            if (value == null || !value.isValid) {
                editor
                    .remove(AppSettingsPolicy.PREF_HOME_LAT)
                    .remove(AppSettingsPolicy.PREF_HOME_LON)
                    .remove(AppSettingsPolicy.PREF_HOME_LABEL)
                    .remove(AppSettingsPolicy.PREF_HOME_RADIUS_M)
            } else {
                editor
                    .putString(AppSettingsPolicy.PREF_HOME_LAT, value.point.latitude.toString())
                    .putString(AppSettingsPolicy.PREF_HOME_LON, value.point.longitude.toString())
                    .putString(
                        AppSettingsPolicy.PREF_HOME_LABEL,
                        value.label.trim().ifBlank { HomePlace.DEFAULT_LABEL }.take(80)
                    )
                    .putString(
                        AppSettingsPolicy.PREF_HOME_RADIUS_M,
                        value.radiusMeters.coerceIn(
                            HomePlace.MIN_RADIUS_METERS,
                            HomePlace.MAX_RADIUS_METERS
                        ).toString()
                    )
            }
            editor.apply()
        }

    var timeRulesOnlyAtHome: Boolean
        get() = prefs.getBoolean(
            AppSettingsPolicy.PREF_TIME_RULES_ONLY_AT_HOME,
            AppSettingsPolicy.DEFAULT_TIME_RULES_ONLY_AT_HOME
        )
        set(value) {
            prefs.edit().putBoolean(AppSettingsPolicy.PREF_TIME_RULES_ONLY_AT_HOME, value).apply()
        }
}
