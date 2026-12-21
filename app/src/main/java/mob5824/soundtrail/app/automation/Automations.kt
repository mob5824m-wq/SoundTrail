package mob5824.soundtrail.app.automation

import android.content.Context
import mob5824.soundtrail.app.data.GeoPoint
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** The app's motion vocabulary, read from GPS speed by [MotionClassifier]. */
enum class MotionKind(val label: String) { STATIONARY("Stationary"), WALKING("Walking"), RUNNING("Running"), DRIVING("Driving") }

/** Pure speed-based classification. Speeds are m/s; NaN/negative counts as stationary. */
object MotionClassifier {
    const val WALKING_MIN_MPS = 0.5f
    const val RUNNING_MIN_MPS = 2.6f
    const val DRIVING_MIN_MPS = 7.5f

    fun classify(speedMps: Float): MotionKind = when {
        !speedMps.isFinite() || speedMps < WALKING_MIN_MPS -> MotionKind.STATIONARY
        speedMps < RUNNING_MIN_MPS -> MotionKind.WALKING
        speedMps < DRIVING_MIN_MPS -> MotionKind.RUNNING
        else -> MotionKind.DRIVING
    }
}

/**
 * The listener's saved Home spot, kept strictly on-device in `soundtrail_settings`.
 *
 * Used to restrict time-window automations (globally or per-rule via [AutomationRule.onlyAtHome])
 * so morning or bedtime playlists only fire while the listener is actually at home.
 */
data class HomePlace(
    val point: GeoPoint,
    val label: String = DEFAULT_LABEL,
    val radiusMeters: Double = DEFAULT_RADIUS_METERS
) {
    val isValid: Boolean
        get() = point.isValid() &&
            radiusMeters.isFinite() &&
            radiusMeters in MIN_RADIUS_METERS..MAX_RADIUS_METERS

    fun contains(location: GeoPoint?): Boolean =
        isValid && location != null && location.isValid() && location.distanceTo(point) <= radiusMeters

    companion object {
        const val DEFAULT_LABEL = "Home"
        const val DEFAULT_RADIUS_METERS = 150.0
        const val MIN_RADIUS_METERS = 20.0
        const val MAX_RADIUS_METERS = 2000.0
    }
}

data class TriggerContext(
    val motion: MotionKind,
    val location: GeoPoint?,
    val minuteOfDay: Int,
    val home: HomePlace? = null,
    val timeRulesOnlyAtHome: Boolean = false,
    /** ISO day of week: 1 = Monday .. 7 = Sunday; null skips day filtering. */
    val dayOfWeek: Int? = null
)

/**
 * A playlist trigger. Conditions are ANDed; at least one must be set.
 * [activity] null means any motion is accepted when a place or time is set, and means
 * "no motion condition" when it is the only unset condition.
 */
data class AutomationRule(
    val id: String,
    val name: String,
    val playlistId: String,
    val enabled: Boolean = true,
    val place: GeoPoint? = null,
    val radiusMeters: Double = 150.0,
    val onlyAtHome: Boolean = false,
    val activity: MotionKind? = null,
    val fromMinute: Int? = null,
    val toMinute: Int? = null,
    val cooldownMinutes: Long = 15L,
    /** ISO days of week (1=Mon..7=Sun) when this rule may fire; empty means every day. */
    val daysOfWeek: Set<Int> = emptySet(),
    /** True to start playing immediately via PlaybackHub instead of only posting a notification. */
    val autoPlay: Boolean = false,
    /** True to fire at most once per active time window instead of repeating every cooldown. */
    val oncePerWindow: Boolean = false,
    /** Optional pin id when this schedule is attached to a specific soundspot on the map. */
    val pinId: String? = null
) {
    val hasTimeWindow: Boolean
        get() = fromMinute != null && toMinute != null

    val hasCondition: Boolean
        get() = place != null || onlyAtHome || activity != null || hasTimeWindow

    fun requiresHome(timeRulesOnlyAtHome: Boolean): Boolean =
        onlyAtHome || (hasTimeWindow && place == null && timeRulesOnlyAtHome)

    /** True when this rule is scheduled for the given soundspot ([pinId] or same coordinates). */
    fun matchesPin(pinId: String, pinPoint: GeoPoint): Boolean {
        if (this.pinId != null) return this.pinId == pinId
        if (onlyAtHome) return false
        val p = place ?: return false
        return p.isValid() && pinPoint.isValid() && p.distanceTo(pinPoint) <= 25.0
    }

    fun effectiveCooldownMinutes(): Long {
        if (oncePerWindow && fromMinute != null && toMinute != null) {
            return maxOf(cooldownMinutes, windowDurationMinutes(fromMinute, toMinute).toLong() + 1L)
        }
        return cooldownMinutes
    }

    fun satisfiedBy(context: TriggerContext): Boolean {
        if (!enabled || !hasCondition) return false
        if (daysOfWeek.isNotEmpty() && context.dayOfWeek != null && context.dayOfWeek !in daysOfWeek) {
            return false
        }
        if (requiresHome(context.timeRulesOnlyAtHome)) {
            val home = context.home ?: return false
            if (!home.contains(context.location)) return false
        }
        place?.let { target ->
            val here = context.location ?: return false
            if (here.distanceTo(target) > radiusMeters) return false
        }
        activity?.let { wanted ->
            if (context.motion != wanted) return false
        }
        if (fromMinute != null && toMinute != null &&
            !timeWindowContains(context.minuteOfDay, fromMinute, toMinute)
        ) return false
        return true
    }

    companion object {
        /** Windows may wrap midnight (22:00–02:00). End minute is inclusive. */
        fun timeWindowContains(minuteOfDay: Int, fromMinute: Int, toMinute: Int): Boolean {
            if (minuteOfDay !in 0..MINUTES_PER_DAY - 1) return false
            if (fromMinute !in 0..MINUTES_PER_DAY - 1 || toMinute !in 0..MINUTES_PER_DAY - 1) return false
            return if (fromMinute <= toMinute) {
                minuteOfDay in fromMinute..toMinute
            } else {
                minuteOfDay >= fromMinute || minuteOfDay <= toMinute
            }
        }

        /** Length of a time window in minutes (handles midnight wrap). */
        fun windowDurationMinutes(fromMinute: Int, toMinute: Int): Int {
            val f = fromMinute.coerceIn(0, MINUTES_PER_DAY - 1)
            val t = toMinute.coerceIn(0, MINUTES_PER_DAY - 1)
            return if (f <= t) t - f else (MINUTES_PER_DAY - f) + t
        }

        /** Formats a minute-of-day (0..1439) as a clean 12-hour clock label (e.g. "7:30 AM"). */
        fun formatTime12h(minuteOfDay: Int): String {
            val safe = minuteOfDay.coerceIn(0, MINUTES_PER_DAY - 1)
            val h24 = safe / 60
            val m = safe % 60
            val amPm = if (h24 < 12) "AM" else "PM"
            val h12 = when {
                h24 == 0 -> 12
                h24 > 12 -> h24 - 12
                else -> h24
            }
            return "$h12:%02d $amPm".format(m)
        }

        /** Formats an ISO day-of-week set (1=Mon..7=Sun) into a compact label. */
        fun formatDays(days: Set<Int>): String {
            val valid = days.filter { it in 1..7 }.toSet()
            if (valid.isEmpty() || valid.size == 7) return "Every day"
            if (valid == WEEKDAYS) return "Weekdays"
            if (valid == WEEKENDS) return "Weekends"
            val labels = mapOf(
                1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat", 7 to "Sun"
            )
            // Display Sunday first only when weekend-like, otherwise Mon..Sun.
            return listOf(1, 2, 3, 4, 5, 6, 7).filter { it in valid }.mapNotNull { labels[it] }.joinToString(", ")
        }

        const val MINUTES_PER_DAY = 24 * 60
        val DEFAULT_COOLDOWN_MINUTES = 15L
        val WEEKDAYS = setOf(1, 2, 3, 4, 5)
        val WEEKENDS = setOf(6, 7)
    }
}

/** Edge-free, cooldown-based triggering: a rule fires again only after its cooldown lapses. */
object AutomationEngine {
    fun due(
        rules: List<AutomationRule>,
        context: TriggerContext,
        nowMs: Long,
        lastFiredAt: (String) -> Long?
    ): List<AutomationRule> = rules.filter { rule ->
        rule.satisfiedBy(context) && when (val fired = lastFiredAt(rule.id)) {
            null -> true
            else -> nowMs - fired >= rule.effectiveCooldownMinutes() * 60_000L
        }
    }
}

/** Persists rules and local last-fired timestamps; optional sync sends rules only as ciphertext. */
class AutomationStore(
    context: Context,
    private val onChanged: (() -> Unit)? = null
) {
    private val prefs = context.getSharedPreferences("soundtrail_automations", Context.MODE_PRIVATE)

    fun all(): List<AutomationRule> {
        val array = runCatching { JSONArray(prefs.getString("rules", "[]")) }.getOrNull()
            ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            runCatching {
                val entry = array.getJSONObject(index)
                val place = entry.optJSONObject("place")?.let {
                    GeoPoint(it.getDouble("lat"), it.getDouble("lon"))
                }?.takeIf(GeoPoint::isValid)
                val activity = entry.optString("activity").takeIf { it.isNotBlank() && it != "null" }
                    ?.let { name -> MotionKind.entries.firstOrNull { it.name == name } }
                val daysArr = entry.optJSONArray("daysOfWeek")
                val days = HashSet<Int>()
                if (daysArr != null) {
                    for (d in 0 until daysArr.length()) {
                        val v = daysArr.optInt(d, -1)
                        if (v in 1..7) days.add(v)
                    }
                }
                AutomationRule(
                    id = entry.getString("id"),
                    name = entry.getString("name"),
                    playlistId = entry.getString("playlistId"),
                    enabled = entry.optBoolean("enabled", true),
                    place = place,
                    radiusMeters = entry.optDouble("radius", 150.0),
                    onlyAtHome = entry.optBoolean("onlyAtHome", false),
                    activity = activity,
                    fromMinute = entry.optInt("fromMinute", -1).takeIf { it >= 0 },
                    toMinute = entry.optInt("toMinute", -1).takeIf { it >= 0 },
                    cooldownMinutes = entry.optLong("cooldown", AutomationRule.DEFAULT_COOLDOWN_MINUTES),
                    daysOfWeek = days,
                    autoPlay = entry.optBoolean("autoPlay", false),
                    oncePerWindow = entry.optBoolean("oncePerWindow", false),
                    pinId = entry.optString("pinId", "").trim().takeIf { it.isNotEmpty() }
                )
            }.getOrNull()
        }
    }

    fun save(rule: AutomationRule) {
        replaceAll(all().filterNot { it.id == rule.id } + rule)
    }

    /** Applies a complete caller snapshot without extra reads or sync-journal events. */
    fun replaceAll(rules: List<AutomationRule>) = write(rules)

    fun remove(id: String) = replaceAll(all().filterNot { it.id == id })

    /**
     * Restores rules from a backup; ids already saved are kept as they are, so importing
     * never rewrites a locally edited rule. Returns how many were added.
     */
    fun merge(incoming: List<AutomationRule>): Int {
        val have = all()
        val ids = have.mapTo(HashSet()) { it.id }
        val fresh = incoming.filterNot { it.id in ids }
        if (fresh.isNotEmpty()) write(have + fresh)
        return fresh.size
    }

    fun lastFiredAt(id: String): Long? = prefs.getLong("fired:$id", -1L).takeIf { it >= 0 }

    fun markFired(id: String, atMs: Long) {
        prefs.edit().putLong("fired:$id", atMs).apply()
    }

    private fun write(rules: List<AutomationRule>) {
        val array = JSONArray()
        rules.forEach { rule ->
            array.put(JSONObject().apply {
                put("id", rule.id)
                put("name", rule.name)
                put("playlistId", rule.playlistId)
                put("enabled", rule.enabled)
                rule.place?.let {
                    put("place", JSONObject().put("lat", it.latitude).put("lon", it.longitude))
                }
                put("radius", rule.radiusMeters)
                if (rule.onlyAtHome) put("onlyAtHome", true)
                rule.activity?.let { put("activity", it.name) }
                rule.fromMinute?.let { put("fromMinute", it) }
                rule.toMinute?.let { put("toMinute", it) }
                put("cooldown", rule.cooldownMinutes)
                if (rule.daysOfWeek.isNotEmpty()) {
                    put("daysOfWeek", JSONArray().also { arr ->
                        rule.daysOfWeek.filter { it in 1..7 }.sorted().forEach { arr.put(it) }
                    })
                }
                if (rule.autoPlay) put("autoPlay", true)
                if (rule.oncePerWindow) put("oncePerWindow", true)
                rule.pinId?.takeIf { it.isNotBlank() }?.let { put("pinId", it) }
            })
        }
        prefs.edit().putString("rules", array.toString()).apply()
        onChanged?.invoke()
    }
}

/** Snapshot of the watch service, shown on the Lists tab. */
data class WatchStatus(
    val running: Boolean = false,
    val motion: MotionKind = MotionKind.STATIONARY,
    val location: GeoPoint? = null,
    val minuteOfDay: Int = 0,
    val updatedAt: Long = 0L
) {
    fun clock(): String = "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)
}
