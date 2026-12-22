package mob5824.soundtrail.app.data

import android.content.Context
import mob5824.soundtrail.app.automation.HomePlace
import mob5824.soundtrail.app.integrations.CoverArtPolicy
import mob5824.soundtrail.app.integrations.MusicProvider

/**
 * Pure policy for app-wide preferences surfaced in the unified Settings screen.
 *
 * Preferences share the existing `soundtrail_settings` file so no new file enters the backup
 * allowlist rules.
 */
internal object AppSettingsPolicy {
    const val SETTINGS_PREFS = CoverArtPolicy.SETTINGS_PREFS
    const val PREF_SPEAK_REPLIES = "speak_replies"
    const val PREF_VOICE_PRESET = "voice_preset"
    const val PREF_SEARCH_PROVIDER = "default_search_provider"
    const val PREF_PIN_ARRIVAL_ALERTS = "pin_arrival_alerts"
    const val PREF_HOME_LAT = "home_lat"
    const val PREF_HOME_LON = "home_lon"
    const val PREF_HOME_LABEL = "home_label"
    const val PREF_HOME_RADIUS_M = "home_radius_m"
    const val PREF_TIME_RULES_ONLY_AT_HOME = "time_rules_only_at_home"
    const val PREF_CAR_AUTO_START_WAKE_WORD = "car_auto_start_wake_word"
    const val PREF_AUTO_CHECK_UPDATES = "auto_check_updates"
    const val PREF_AUTO_DOWNLOAD_UPDATES = "auto_download_updates"
    const val PREF_LAST_UPDATE_CHECK_AT = "last_update_check_at"
    const val PREF_SHARE_ANONYMOUS_ANALYTICS = "share_anonymous_analytics"
    const val PREF_WALK_MODE_TRAIL_ID = "walk_mode_trail_id"
    const val PREF_WALK_MODE_STOP_INDEX = "walk_mode_stop_index"
    const val PREF_CHRISTMAS_THEME_ENABLED = "christmas_theme_enabled"
    const val PREF_CHRISTMAS_PROMPT_SHOWN = "christmas_theme_prompt_shown"
    const val PREF_APP_THEME = "app_theme"
    const val PREF_CHRISTMAS_SNOWFALL_ENABLED = "christmas_snowfall_enabled"
    const val PREF_FIRST_INSTALL_PERMISSIONS_PROMPTED = "first_install_permissions_prompted"
    const val PREF_FIRST_INSTALL_SETUP_PROMPTED = "first_install_setup_prompted"
    const val PREF_LAST_SEEN_VERSION_CODE = "last_seen_version_code"
    const val DEFAULT_SPEAK_REPLIES = true
    const val DEFAULT_VOICE_PRESET = "warm"
    const val DEFAULT_PIN_ARRIVAL_ALERTS = true
    const val DEFAULT_TIME_RULES_ONLY_AT_HOME = false
    const val DEFAULT_CAR_AUTO_START_WAKE_WORD = false
    const val DEFAULT_AUTO_CHECK_UPDATES = true
    const val DEFAULT_AUTO_DOWNLOAD_UPDATES = true
    const val DEFAULT_SHARE_ANONYMOUS_ANALYTICS = false
    const val DEFAULT_CHRISTMAS_THEME_ENABLED = false
    const val DEFAULT_CHRISTMAS_SNOWFALL_ENABLED = true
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
    /** Pure seasonal check: auto-prompt the optional Christmas theme only during December. */
    fun shouldPromptChristmasTheme(
        promptShown: Boolean,
        savedThemeKey: String?,
        month1Based: Int
    ): Boolean {
        if (promptShown) return false
        if (!savedThemeKey.isNullOrBlank()) return false
        return month1Based == 12
    }

    /** Runtime permissions requested once on first install so location, voice, and alerts work immediately. */
    fun firstInstallRuntimePermissions(sdkInt: Int): List<String> = buildList {
        add("android.permission.ACCESS_FINE_LOCATION")
        add("android.permission.ACCESS_COARSE_LOCATION")
        add("android.permission.RECORD_AUDIO")
        if (sdkInt >= 33) {
            add("android.permission.POST_NOTIFICATIONS")
        }
    }
}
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

    var voicePresetKey: String
        get() = prefs.getString(
            AppSettingsPolicy.PREF_VOICE_PRESET,
            AppSettingsPolicy.DEFAULT_VOICE_PRESET
        )?.trim()?.takeIf { it.isNotEmpty() } ?: AppSettingsPolicy.DEFAULT_VOICE_PRESET
        set(value) {
            prefs.edit().putString(AppSettingsPolicy.PREF_VOICE_PRESET, value).apply()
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

    var christmasThemeEnabled: Boolean
        get() = prefs.getBoolean(
            AppSettingsPolicy.PREF_CHRISTMAS_THEME_ENABLED,
            AppSettingsPolicy.DEFAULT_CHRISTMAS_THEME_ENABLED
        )
        set(value) {
            prefs.edit().putBoolean(AppSettingsPolicy.PREF_CHRISTMAS_THEME_ENABLED, value).apply()
        }

    var appThemeKey: String
        get() {
            val saved = prefs.getString(AppSettingsPolicy.PREF_APP_THEME, null)?.trim()
            if (!saved.isNullOrEmpty()) return saved
            return if (christmasThemeEnabled) "christmas" else "default"
        }
        set(value) {
            prefs.edit()
                .putString(AppSettingsPolicy.PREF_APP_THEME, value)
                .putBoolean(AppSettingsPolicy.PREF_CHRISTMAS_THEME_ENABLED, value == "christmas")
                .apply()
        }

    val hasExplicitThemeChoice: Boolean
        get() = !prefs.getString(AppSettingsPolicy.PREF_APP_THEME, null).isNullOrBlank()

    var christmasSnowfallEnabled: Boolean
        get() = prefs.getBoolean(
            AppSettingsPolicy.PREF_CHRISTMAS_SNOWFALL_ENABLED,
            AppSettingsPolicy.DEFAULT_CHRISTMAS_SNOWFALL_ENABLED
        )
        set(value) {
            prefs.edit().putBoolean(AppSettingsPolicy.PREF_CHRISTMAS_SNOWFALL_ENABLED, value).apply()
        }

    var firstInstallPermissionsPrompted: Boolean
        get() = prefs.getBoolean(AppSettingsPolicy.PREF_FIRST_INSTALL_PERMISSIONS_PROMPTED, false)
        set(value) {
            prefs.edit().putBoolean(AppSettingsPolicy.PREF_FIRST_INSTALL_PERMISSIONS_PROMPTED, value).apply()
        }

    var firstInstallSetupPrompted: Boolean
        get() = prefs.getBoolean(AppSettingsPolicy.PREF_FIRST_INSTALL_SETUP_PROMPTED, false)
        set(value) {
            prefs.edit().putBoolean(AppSettingsPolicy.PREF_FIRST_INSTALL_SETUP_PROMPTED, value).apply()
        }

    var christmasPromptShown: Boolean
        get() = prefs.getBoolean(AppSettingsPolicy.PREF_CHRISTMAS_PROMPT_SHOWN, false)
        set(value) {
            prefs.edit().putBoolean(AppSettingsPolicy.PREF_CHRISTMAS_PROMPT_SHOWN, value).apply()
        }

    var lastSeenVersionCode: Long
        get() = prefs.getLong(AppSettingsPolicy.PREF_LAST_SEEN_VERSION_CODE, 0L)
        set(value) {
            prefs.edit().putLong(AppSettingsPolicy.PREF_LAST_SEEN_VERSION_CODE, value).apply()
        }

    var carAutoStartWakeWord: Boolean
        get() = prefs.getBoolean(
            AppSettingsPolicy.PREF_CAR_AUTO_START_WAKE_WORD,
            AppSettingsPolicy.DEFAULT_CAR_AUTO_START_WAKE_WORD
        )
        set(value) {
            prefs.edit().putBoolean(AppSettingsPolicy.PREF_CAR_AUTO_START_WAKE_WORD, value).apply()
        }

    var autoCheckUpdates: Boolean
        get() = prefs.getBoolean(
            AppSettingsPolicy.PREF_AUTO_CHECK_UPDATES,
            AppSettingsPolicy.DEFAULT_AUTO_CHECK_UPDATES
        )
        set(value) {
            prefs.edit().putBoolean(AppSettingsPolicy.PREF_AUTO_CHECK_UPDATES, value).apply()
        }

    var autoDownloadUpdates: Boolean
        get() = prefs.getBoolean(
            AppSettingsPolicy.PREF_AUTO_DOWNLOAD_UPDATES,
            AppSettingsPolicy.DEFAULT_AUTO_DOWNLOAD_UPDATES
        )
        set(value) {
            prefs.edit().putBoolean(AppSettingsPolicy.PREF_AUTO_DOWNLOAD_UPDATES, value).apply()
        }

    var lastUpdateCheckAtMs: Long
        get() = prefs.getLong(AppSettingsPolicy.PREF_LAST_UPDATE_CHECK_AT, 0L)
        set(value) {
            prefs.edit().putLong(AppSettingsPolicy.PREF_LAST_UPDATE_CHECK_AT, value).apply()
        }

    var shareAnonymousAnalytics: Boolean
        get() = prefs.getBoolean(
            AppSettingsPolicy.PREF_SHARE_ANONYMOUS_ANALYTICS,
            AppSettingsPolicy.DEFAULT_SHARE_ANONYMOUS_ANALYTICS
        )
        set(value) {
            prefs.edit().putBoolean(AppSettingsPolicy.PREF_SHARE_ANONYMOUS_ANALYTICS, value).apply()
        }

    val walkModeTrailId: String?
        get() = prefs.getString(AppSettingsPolicy.PREF_WALK_MODE_TRAIL_ID, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    val walkModeStopIndex: Int
        get() = prefs.getInt(AppSettingsPolicy.PREF_WALK_MODE_STOP_INDEX, -1)

    fun setWalkSession(trailId: String?, stopIndex: Int) {
        val clean = trailId?.trim()?.takeIf { it.isNotEmpty() }
        val editor = prefs.edit()
        if (clean == null) {
            editor
                .remove(AppSettingsPolicy.PREF_WALK_MODE_TRAIL_ID)
                .remove(AppSettingsPolicy.PREF_WALK_MODE_STOP_INDEX)
        } else {
            editor
                .putString(AppSettingsPolicy.PREF_WALK_MODE_TRAIL_ID, clean)
                .putInt(AppSettingsPolicy.PREF_WALK_MODE_STOP_INDEX, stopIndex)
        }
        editor.apply()
    }
}
