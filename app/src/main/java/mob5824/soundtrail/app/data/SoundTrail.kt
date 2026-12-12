package mob5824.soundtrail.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/**
 * An ordered sequence of geotagged pins forming a walk, drive, or listening story.
 *
 * Stored locally on the phone as pin ids in route order so editing or deleting a pin never
 * leaves stale track metadata behind.
 */
data class SoundTrail(
    val id: String,
    val name: String,
    val note: String,
    val pinIds: List<String>,
    val createdAt: Long
)

/** Live Walk Mode progress along an active [SoundTrail]. */
internal data class TrailWalkProgress(
    val trailId: String,
    val trailName: String,
    val currentStopIndex: Int,
    val totalStops: Int,
    val nextStopIndex: Int?,
    val nextStopTitle: String?,
    val nextStopPlace: String?,
    val distanceToNextMeters: Double?
) {
    val finished: Boolean get() = totalStops > 0 && currentStopIndex >= totalStops - 1

    fun summaryLine(handsFreeGps: Boolean): String {
        if (totalStops <= 0) return "No stops saved on this trail."
        if (finished) {
            return "Route complete · all $totalStops stops reached"
        }
        val modeTag = if (handsFreeGps) "Hands-free GPS" else "Tap Locate or turn on GPS watch"
        val nextIdx = nextStopIndex ?: return modeTag
        val spot = listOfNotNull(
            nextStopTitle?.takeIf { it.isNotBlank() },
            nextStopPlace?.takeIf {
                it.isNotBlank() && !it.equals("Somewhere special", ignoreCase = true)
            }
        ).joinToString(" at ").ifBlank { "Stop ${nextIdx + 1}" }
        val dist = distanceToNextMeters?.let {
            " (${SoundTrailLogic.formatTrailDistance(it)} away)"
        }.orEmpty()
        return "$modeTag · Next: Stop ${nextIdx + 1}/$totalStops — $spot$dist"
    }
}

/** Pure route math and walk-mode progression for [SoundTrail], kept free of Android types. */
internal object SoundTrailLogic {

    /** Default arrival radius for Walk Mode auto-advance along a trail. */
    const val DEFAULT_ARRIVAL_METERS = 75.0

    /** Resolves a trail's pin ids into live [MusicPin]s in route order, skipping deleted pins. */
    fun orderedPins(trail: SoundTrail, pins: List<MusicPin>): List<MusicPin> {
        if (trail.pinIds.isEmpty() || pins.isEmpty()) return emptyList()
        val byId = pins.associateBy { it.id }
        val out = ArrayList<MusicPin>(trail.pinIds.size)
        val seen = HashSet<String>()
        for (id in trail.pinIds) {
            if (!seen.add(id)) continue
            val pin = byId[id] ?: continue
            out.add(pin)
        }
        return out
    }

    /** Sum of straight-line distances between consecutive stops along the route, in meters. */
    fun totalDistanceMeters(stops: List<MusicPin>): Double {
        if (stops.size < 2) return 0.0
        var sum = 0.0
        for (i in 0 until stops.size - 1) {
            sum += stops[i].point.distanceTo(stops[i + 1].point)
        }
        return sum
    }

    /** Compact route distance label (e.g. "620 m" or "2.4 km"). */
    fun formatTrailDistance(meters: Double): String {
        val safe = meters.coerceAtLeast(0.0)
        return if (safe < 1_000.0) {
            "${safe.toInt()} m"
        } else {
            String.format(Locale.US, "%.1f km", safe / 1_000.0)
        }
    }

    /**
     * Walk Mode progression: given the listener's current GPS fix and the stop index currently
     * playing (`currentIndex`, or -1 before the first stop), returns the index of the next stop
     * they just arrived at within [arrivalRadiusMeters], or null if they have not reached a new
     * stop yet.
     */
    fun nextStopForLocation(
        stops: List<MusicPin>,
        current: GeoPoint,
        currentIndex: Int,
        arrivalRadiusMeters: Double = DEFAULT_ARRIVAL_METERS
    ): Int? {
        if (stops.isEmpty() || !current.isValid()) return null
        val start = (currentIndex + 1).coerceAtLeast(0)
        if (start >= stops.size) return null
        var bestIndex: Int? = null
        var bestDistance = Double.POSITIVE_INFINITY
        for (i in start until stops.size) {
            val dist = current.distanceTo(stops[i].point)
            if (dist <= arrivalRadiusMeters && dist < bestDistance) {
                bestDistance = dist
                bestIndex = i
            }
        }
        return bestIndex
    }

    /** Computes live distance and next-stop progress for an active Walk Mode trail. */
    fun progress(
        trail: SoundTrail,
        stops: List<MusicPin>,
        currentStopIndex: Int,
        location: GeoPoint?
    ): TrailWalkProgress {
        val total = stops.size
        val nextIdx = (currentStopIndex + 1).coerceAtLeast(0).takeIf { it < total }
        val nextStop = nextIdx?.let { stops[it] }
        val dist = if (nextStop != null && location != null && location.isValid()) {
            location.distanceTo(nextStop.point)
        } else {
            null
        }
        return TrailWalkProgress(
            trailId = trail.id,
            trailName = trail.name,
            currentStopIndex = currentStopIndex,
            totalStops = total,
            nextStopIndex = nextIdx,
            nextStopTitle = nextStop?.title,
            nextStopPlace = nextStop?.place,
            distanceToNextMeters = dist
        )
    }

    fun newId(): String = UUID.randomUUID().toString()
}

/** Local SharedPreferences persistence for Sound Trails. */
internal class TrailStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(): List<SoundTrail> {
        val raw = prefs.getString(KEY_TRAILS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val list = ArrayList<SoundTrail>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val name = obj.optString("name", "").trim()
                if (id.isEmpty() || name.isEmpty()) continue
                val pinArr = obj.optJSONArray("pinIds")
                val pinIds = ArrayList<String>()
                if (pinArr != null) {
                    for (j in 0 until pinArr.length()) {
                        val pid = pinArr.optString(j, "").trim()
                        if (pid.isNotEmpty()) pinIds.add(pid)
                    }
                }
                if (pinIds.size < 2) continue
                list.add(
                    SoundTrail(
                        id = id,
                        name = name,
                        note = obj.optString("note", "").trim(),
                        pinIds = pinIds,
                        createdAt = obj.optLong("createdAt", 0L)
                    )
                )
            }
            list.sortedByDescending { it.createdAt }
        }.getOrElse { emptyList() }
    }

    fun save(trail: SoundTrail): List<SoundTrail> {
        val current = all().filterNot { it.id == trail.id }
        val updated = listOf(trail) + current
        write(updated)
        return updated
    }

    fun delete(id: String): List<SoundTrail> {
        val updated = all().filterNot { it.id == id }
        write(updated)
        return updated
    }

    /** Additively merges imported trails by id, preserving any existing local trail edits. */
    fun merge(incoming: List<SoundTrail>): Int {
        if (incoming.isEmpty()) return 0
        val have = all()
        val existingIds = have.mapTo(HashSet()) { it.id }
        val fresh = incoming.filter { it.id.isNotBlank() && it.pinIds.size >= 2 && it.id !in existingIds }
        if (fresh.isNotEmpty()) {
            write((fresh + have).sortedByDescending { it.createdAt })
        }
        return fresh.size
    }

    private fun write(trails: List<SoundTrail>) {
        val array = JSONArray()
        for (trail in trails) {
            val pinArr = JSONArray()
            for (pid in trail.pinIds) pinArr.put(pid)
            array.put(
                JSONObject()
                    .put("id", trail.id)
                    .put("name", trail.name)
                    .put("note", trail.note)
                    .put("pinIds", pinArr)
                    .put("createdAt", trail.createdAt)
            )
        }
        prefs.edit().putString(KEY_TRAILS, array.toString()).apply()
    }

    companion object {
        private const val PREFS = "soundtrail_trails"
        private const val KEY_TRAILS = "trails"
    }
}
