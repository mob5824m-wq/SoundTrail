package mob5824.soundtrail.app.data

import android.content.Context
import org.json.JSONObject
import mob5824.soundtrail.app.integrations.MusicProvider

/**
 * Closed allowlist of coarse feature counters that an opted-in Soundtrail install may batch and
 * send anonymously to `POST /v1/analytics` on its configured sync server.
 *
 * Deliberately incapable of carrying song links, track titles, coordinates, place names, account
 * identities, or entry-quiz answers. Off by default (`AppSettingsPolicy.DEFAULT_SHARE_ANONYMOUS_ANALYTICS`).
 */
internal enum class AppMetricKey(val wireKey: String) {
    APP_LAUNCHES("app_launches"),
    PLAYS_YOUTUBE_MUSIC("plays_youtube_music"),
    PLAYS_JELLYFIN("plays_jellyfin"),
    PLAYS_LOCAL_AUDIO("plays_local_audio"),
    PINS_CREATED("pins_created"),
    PINS_EDITED("pins_edited"),
    POSTCARDS_SHARED("postcards_shared"),
    TRAILS_CREATED("trails_created"),
    WALK_MODE_SESSIONS("walk_mode_sessions"),
    MOOD_MIXES("mood_mixes"),
    ASSISTANT_QUERIES("assistant_queries"),
    CAR_WAKE_COMMANDS("car_wake_commands"),
    COMMUNITY_PLAYLISTS_USED("community_playlists_used"),
    LYRICS_OPENED("lyrics_opened"),
    SYNC_RUNS("sync_runs"),
    BACKUPS_CREATED("backups_created"),
    SEARCHES_RUN("searches_run");

    companion object {
        fun fromWireKey(raw: String?): AppMetricKey? {
            val clean = raw?.trim().orEmpty()
            return entries.firstOrNull { it.wireKey == clean }
        }

        fun forProvider(provider: MusicProvider?): AppMetricKey = when (provider) {
            MusicProvider.YOUTUBE_MUSIC -> PLAYS_YOUTUBE_MUSIC
            MusicProvider.JELLYFIN -> PLAYS_JELLYFIN
            null -> PLAYS_LOCAL_AUDIO
        }
    }
}

/**
 * Pure, JVM-testable payload builder and sanitizer for opt-in anonymous app analytics batches.
 */
internal object AppAnalyticsPolicy {

    const val SCHEMA_VERSION = 1
    const val MAX_DELTA_PER_METRIC = 10_000
    const val FLUSH_MIN_INTERVAL_MS = 15L * 60L * 1_000L
    const val FLUSH_BATCH_THRESHOLD = 10

    private val versionPattern = Regex("^[0-9A-Za-z._+-]{1,32}$")

    fun sanitizeAppVersion(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (versionPattern.matches(trimmed)) trimmed else "unknown"
    }

    /**
     * Builds the strict 4-field `POST /v1/analytics` envelope from positive counter deltas, or
     * null when there is nothing valid to send.
     */
    fun buildAnonymousPayload(
        appVersion: String?,
        pending: Map<AppMetricKey, Int>
    ): JSONObject? {
        val metricsObj = JSONObject()
        for ((key, rawCount) in pending) {
            if (rawCount <= 0) continue
            metricsObj.put(key.wireKey, rawCount.coerceAtMost(MAX_DELTA_PER_METRIC))
        }
        if (metricsObj.length() == 0) return null
        return JSONObject()
            .put("schema", SCHEMA_VERSION)
            .put("appVersion", sanitizeAppVersion(appVersion))
            .put("platform", "android")
            .put("metrics", metricsObj)
    }

    /**
     * True when queued anonymous counters should be flushed automatically in the background.
     */
    fun shouldAutoFlush(
        enabled: Boolean,
        pending: Map<AppMetricKey, Int>,
        lastFlushAtMs: Long,
        nowMs: Long,
        force: Boolean = false
    ): Boolean {
        if (!enabled) return false
        val total = pending.values.filter { it > 0 }.sum()
        if (total <= 0) return false
        if (force || total >= FLUSH_BATCH_THRESHOLD) return true
        return lastFlushAtMs <= 0L || (nowMs - lastFlushAtMs) >= FLUSH_MIN_INTERVAL_MS
    }
}

/**
 * Persists pending opt-in anonymous counter deltas inside the existing `soundtrail_insights`
 * preference file (excluded from backups by omission). When opt-in sharing is disabled, nothing
 * is queued here.
 */
internal class AppAnalyticsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun recordIfEnabled(
        metric: AppMetricKey,
        enabled: Boolean,
        delta: Int = 1
    ) {
        if (!enabled || delta <= 0) return
        val pending = readPending().toMutableMap()
        pending[metric] = ((pending[metric] ?: 0) + delta)
            .coerceAtMost(AppAnalyticsPolicy.MAX_DELTA_PER_METRIC)
        prefs.edit()
            .putString(KEY_PENDING_ANONYMOUS, encodeMetricMap(pending))
            .apply()
    }

    @Synchronized
    fun pendingDeltas(): Map<AppMetricKey, Int> = readPending()

    @Synchronized
    fun pendingTotalCount(): Int = readPending().values.filter { it > 0 }.sum()

    @Synchronized
    fun lastFlushAtMs(): Long = prefs.getLong(KEY_LAST_ANONYMOUS_FLUSH_MS, 0L)

    @Synchronized
    fun acknowledgeFlush(
        flushed: Map<AppMetricKey, Int>,
        flushedAtMs: Long = System.currentTimeMillis()
    ) {
        val current = readPending().toMutableMap()
        for ((key, sent) in flushed) {
            val remaining = (current[key] ?: 0) - sent
            if (remaining > 0) current[key] = remaining else current.remove(key)
        }
        prefs.edit()
            .putString(KEY_PENDING_ANONYMOUS, encodeMetricMap(current))
            .putLong(KEY_LAST_ANONYMOUS_FLUSH_MS, flushedAtMs)
            .apply()
    }

    @Synchronized
    fun clearPending() {
        prefs.edit().remove(KEY_PENDING_ANONYMOUS).apply()
    }

    private fun readPending(): Map<AppMetricKey, Int> {
        val raw = prefs.getString(KEY_PENDING_ANONYMOUS, null)
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val out = LinkedHashMap<AppMetricKey, Int>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val wire = keys.next()
                val metric = AppMetricKey.fromWireKey(wire) ?: continue
                val count = obj.optInt(wire, 0)
                if (count > 0) out[metric] = count
            }
            out
        }.getOrElse { emptyMap() }
    }

    private fun encodeMetricMap(values: Map<AppMetricKey, Int>): String {
        val obj = JSONObject()
        for ((key, count) in values) {
            if (count > 0) obj.put(key.wireKey, count)
        }
        return obj.toString()
    }

    companion object {
        private const val PREFS = "soundtrail_insights"
        private const val KEY_PENDING_ANONYMOUS = "analytics_pending_anon_v1"
        private const val KEY_LAST_ANONYMOUS_FLUSH_MS = "analytics_last_anon_flush_ms"
    }
}
