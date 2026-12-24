package mob5824.soundtrail.app.data

import android.content.Context
import mob5824.soundtrail.app.playback.QueueEntry
import mob5824.soundtrail.app.playback.toQueueEntry
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/**
 * A separate playlist assigned to the segment between two consecutive pins on a [SoundTrail].
 *
 * Kept distinct from the song or place playlist attached to either endpoint pin so traveling
 * between Pin A and Pin B can play its own dedicated playlist.
 */
data class TrailLeg(
    val fromPinId: String,
    val toPinId: String,
    val playlistId: String
)

/**
 * An ordered sequence of geotagged pins forming a walk, drive, or listening story, optionally
 * carrying a separate playlist to play between consecutive pins ([legs]).
 *
 * Stored locally on the phone as pin and playlist ids in route order so editing or deleting a pin
 * or playlist never leaves stale track metadata behind.
 */
data class SoundTrail(
    val id: String,
    val name: String,
    val note: String,
    val pinIds: List<String>,
    val createdAt: Long,
    val legs: List<TrailLeg> = emptyList()
)

/** Trigger emitted when the listener leaves [fromPin] along a trail leg that has its own playlist. */
internal data class TrailLegTrigger(
    val trail: SoundTrail,
    val fromPin: MusicPin,
    val toPin: MusicPin,
    val leg: TrailLeg,
    val playlist: Playlist,
    val entries: List<QueueEntry>
)

/**
 * Tracks an ambiguous departure when 2+ Sound Trails leave the same pin (for example Home -> Gym
 * and Home -> Church sharing the same road out of Home) so GPS updates past the fork can switch
 * automatically to whichever destination the listener is actually heading toward.
 */
internal data class TrailForkState(
    val originPoint: GeoPoint,
    val startedAtMs: Long,
    val candidates: List<TrailLegTrigger>,
    val activeTrailId: String? = null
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

    /** Distance beyond a stop at which the listener is considered "between pins" on the next leg. */
    const val LEG_DEPARTURE_METERS = 120.0

    /** Returns the [TrailLeg] assigned between [fromPinId] and [toPinId], or null if none. */
    fun legBetween(trail: SoundTrail, fromPinId: String, toPinId: String): TrailLeg? =
        trail.legs.firstOrNull {
            it.fromPinId == fromPinId && it.toPinId == toPinId && it.playlistId.isNotBlank()
        }

    /**
     * Returns a reversed copy of [trail] for round-trip walks or drives back home, flipping both
     * the stop order and each between-pins [TrailLeg]'s direction so leg playlists still match.
     */
    fun reversed(trail: SoundTrail): SoundTrail = trail.copy(
        pinIds = trail.pinIds.asReversed(),
        legs = trail.legs.map { leg ->
            TrailLeg(
                fromPinId = leg.toPinId,
                toPinId = leg.fromPinId,
                playlistId = leg.playlistId
            )
        }
    )

    /** Returns the [TrailLeg] leaving [stops] at [fromStopIndex] toward the next stop, if any. */
    fun legAfterStop(trail: SoundTrail, stops: List<MusicPin>, fromStopIndex: Int): TrailLeg? {
        if (fromStopIndex < 0 || fromStopIndex + 1 >= stops.size) return null
        return legBetween(trail, stops[fromStopIndex].id, stops[fromStopIndex + 1].id)
    }

    /**
     * Builds the full playback queue for a [SoundTrail]: each stop's pin song interleaved with
     * any separate playlist assigned to the leg between that stop and the next stop.
     */
    fun buildTrailQueue(
        trail: SoundTrail,
        stops: List<MusicPin>,
        playlists: List<Playlist>
    ): List<QueueEntry> {
        if (stops.isEmpty()) return emptyList()
        val playlistsById = playlists.associateBy { it.id }
        val entries = ArrayList<QueueEntry>(stops.size)
        for (i in stops.indices) {
            val stopEntry = stops[i].toQueueEntry()
            if (stopEntry.hasSource) entries.add(stopEntry)
            if (i + 1 < stops.size) {
                val leg = legBetween(trail, stops[i].id, stops[i + 1].id)
                val legPlaylist = leg?.let { playlistsById[it.playlistId] }
                if (legPlaylist != null) {
                    legPlaylist.items
                        .map { it.toQueueEntry(legPlaylist.name) }
                        .filter { it.hasSource }
                        .forEach(entries::add)
                }
            }
        }
        return entries
    }

    /**
     * Detects when the listener leaves a pin that starts a [TrailLeg] with its own separate
     * playlist, so GPS Watch can start the between-pins playlist automatically.
     *
     * If [preferredTrailId] (for example, an active Walk Mode trail) matches, it is chosen first;
     * otherwise the matching trail whose next stop is closest to [location] wins.
     */
    /**
     * Returns every valid [TrailLegTrigger] leaving any pin in `previousInsidePinIds - currentInsidePinIds`.
     * When [preferredTrailId] matches one of the departing trails, only that trail is returned.
     */
    fun detectLegDepartureCandidates(
        previousInsidePinIds: Set<String>,
        currentInsidePinIds: Set<String>,
        trails: List<SoundTrail>,
        pins: List<MusicPin>,
        playlists: List<Playlist>,
        preferredTrailId: String? = null
    ): List<TrailLegTrigger> {
        if (previousInsidePinIds.isEmpty() || trails.isEmpty() || playlists.isEmpty()) return emptyList()
        val departedIds = previousInsidePinIds - currentInsidePinIds
        if (departedIds.isEmpty()) return emptyList()

        val pinsById = pins.associateBy { it.id }
        val playlistsById = playlists.associateBy { it.id }
        val candidates = ArrayList<TrailLegTrigger>()

        for (trail in trails) {
            val stops = orderedPins(trail, pins)
            if (stops.size < 2) continue
            for (i in 0 until stops.size - 1) {
                val fromPin = stops[i]
                val toPin = stops[i + 1]
                if (fromPin.id !in departedIds) continue
                val leg = legBetween(trail, fromPin.id, toPin.id) ?: continue
                val playlist = playlistsById[leg.playlistId] ?: continue
                val entries = playlist.items
                    .map { it.toQueueEntry(playlist.name) }
                    .filter { it.hasSource }
                if (entries.isEmpty()) continue
                if (pinsById[fromPin.id] == null || pinsById[toPin.id] == null) continue
                candidates.add(
                    TrailLegTrigger(
                        trail = trail,
                        fromPin = fromPin,
                        toPin = toPin,
                        leg = leg,
                        playlist = playlist,
                        entries = entries
                    )
                )
            }
        }
        if (candidates.isEmpty()) return emptyList()
        if (!preferredTrailId.isNullOrBlank()) {
            val preferred = candidates.filter { it.trail.id == preferredTrailId }
            if (preferred.isNotEmpty()) return preferred
        }
        return candidates
    }

    fun detectLegDeparture(
        previousInsidePinIds: Set<String>,
        currentInsidePinIds: Set<String>,
        location: GeoPoint?,
        trails: List<SoundTrail>,
        pins: List<MusicPin>,
        playlists: List<Playlist>,
        preferredTrailId: String? = null
    ): TrailLegTrigger? {
        val candidates = detectLegDepartureCandidates(
            previousInsidePinIds = previousInsidePinIds,
            currentInsidePinIds = currentInsidePinIds,
            trails = trails,
            pins = pins,
            playlists = playlists,
            preferredTrailId = preferredTrailId
        )
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()
        if (location != null && location.isValid()) {
            return candidates.minByOrNull { location.distanceTo(it.toPin.point) }
        }
        return candidates.first()
    }

    /**
     * Re-evaluates an ambiguous multi-route departure as the listener moves past a fork.
     *
     * Scores each candidate by net distance progress toward its destination plus heading alignment
     * (cosine similarity between the recent movement vector and the bearing to `toPin`). Returns
     * the winning [TrailLegTrigger] only when one route has positive progress (>= 35 m) and leads
     * the runner-up by a clear margin (>= 55 score units), so shared road segments don't thrash.
     */
    fun resolveForkOnMove(
        fork: TrailForkState,
        previousPoint: GeoPoint?,
        currentPoint: GeoPoint
    ): TrailLegTrigger? {
        if (fork.candidates.size < 2 || !currentPoint.isValid()) return null
        val moveStepMeters = if (previousPoint != null && previousPoint.isValid()) {
            previousPoint.distanceTo(currentPoint)
        } else {
            0.0
        }
        val useHeading = previousPoint != null && moveStepMeters >= 25.0
        val scored = fork.candidates.map { candidate ->
            val target = candidate.toPin.point
            val progressMeters = fork.originPoint.distanceTo(target) - currentPoint.distanceTo(target)
            val headingCos = if (useHeading && previousPoint != null) {
                bearingCosine(previousPoint, currentPoint, target)
            } else {
                0.0
            }
            val score = progressMeters + headingCos * 120.0
            Triple(candidate, progressMeters, score)
        }.sortedByDescending { it.third }

        val best = scored[0]
        val second = scored[1]
        if (best.second < 35.0) return null
        if (best.third - second.third < 55.0) return null
        return best.first
    }

    /**
     * Finds a saved [SoundTrail] matching a spoken/typed destination (e.g. "church" or "gym") so
     * Ask / Car Play can pin that trail as the active route tie-breaker when leaving Home.
     */
    fun findTrailForDestination(
        destination: String,
        trails: List<SoundTrail>,
        pins: List<MusicPin>
    ): SoundTrail? {
        val needle = destination.trim().lowercase(Locale.ROOT)
        if (needle.length < 2 || trails.isEmpty()) return null
        val pinsById = pins.associateBy { it.id }
        val matches = trails.filter { trail ->
            val trailNameMatches = trail.name.lowercase(Locale.ROOT).contains(needle)
            val stopMatches = trail.pinIds.any { id ->
                val pin = pinsById[id] ?: return@any false
                pin.place.lowercase(Locale.ROOT).contains(needle) ||
                    pin.title.lowercase(Locale.ROOT).contains(needle)
            }
            trailNameMatches || stopMatches
        }
        if (matches.isEmpty()) return null
        // Prefer trails that actually have between-pins leg playlists assigned.
        return matches.firstOrNull { it.legs.isNotEmpty() } ?: matches.first()
    }

    /**
     * Returns the closest saved pin within [radiusMeters] of [location], or null when the
     * listener is not currently near any pin. Used on the map so tapping a different pin while
     * standing at one can offer the between-pins driving playlist in one tap.
     */
    fun nearestPinAtLocation(
        location: GeoPoint?,
        pins: List<MusicPin>,
        radiusMeters: Double = LEG_DEPARTURE_METERS
    ): MusicPin? {
        if (location == null || !location.isValid() || pins.isEmpty()) return null
        var best: MusicPin? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (pin in pins) {
            if (!pin.point.isValid()) continue
            val dist = location.distanceTo(pin.point)
            if (dist <= radiusMeters && dist < bestDist) {
                bestDist = dist
                best = pin
            }
        }
        return best
    }

    /**
     * Looks up a playable between-pins [TrailLegTrigger] connecting [fromPinId] to [toPinId].
     *
     * Checks direct `fromPinId -> toPinId` legs first; if none exist, falls back to a leg saved in
     * the reverse direction (`toPinId -> fromPinId`) so a single saved route works both ways.
     */
    fun findLegBetweenPins(
        fromPinId: String,
        toPinId: String,
        trails: List<SoundTrail>,
        pins: List<MusicPin>,
        playlists: List<Playlist>
    ): TrailLegTrigger? {
        if (fromPinId == toPinId || trails.isEmpty() || playlists.isEmpty()) return null
        val pinsById = pins.associateBy { it.id }
        val fromPin = pinsById[fromPinId] ?: return null
        val toPin = pinsById[toPinId] ?: return null
        val playlistsById = playlists.associateBy { it.id }

        fun buildTrigger(trail: SoundTrail, leg: TrailLeg): TrailLegTrigger? {
            val playlist = playlistsById[leg.playlistId] ?: return null
            val entries = playlist.items
                .map { it.toQueueEntry(playlist.name) }
                .filter { it.hasSource }
            if (entries.isEmpty()) return null
            return TrailLegTrigger(
                trail = trail,
                fromPin = fromPin,
                toPin = toPin,
                leg = leg,
                playlist = playlist,
                entries = entries
            )
        }

        for (trail in trails) {
            val direct = legBetween(trail, fromPinId, toPinId) ?: continue
            buildTrigger(trail, direct)?.let { return it }
        }
        for (trail in trails) {
            val reverse = legBetween(trail, toPinId, fromPinId) ?: continue
            buildTrigger(trail, reverse)?.let { return it }
        }
        return null
    }

    /**
     * Returns every playable between-pins [TrailLegTrigger] whose destination (or reverse endpoint)
     * is [toPinId], so tapping a pin on the map can also offer saved rides into that spot.
     */
    fun incomingLegsForPin(
        toPinId: String,
        trails: List<SoundTrail>,
        pins: List<MusicPin>,
        playlists: List<Playlist>
    ): List<TrailLegTrigger> {
        if (trails.isEmpty() || playlists.isEmpty()) return emptyList()
        val pinsById = pins.associateBy { it.id }
        val toPin = pinsById[toPinId] ?: return emptyList()
        val playlistsById = playlists.associateBy { it.id }
        val out = ArrayList<TrailLegTrigger>()
        val seenKeys = HashSet<String>()
        for (trail in trails) {
            for (leg in trail.legs) {
                if (leg.toPinId != toPinId || leg.playlistId.isBlank()) continue
                val fromPin = pinsById[leg.fromPinId] ?: continue
                val playlist = playlistsById[leg.playlistId] ?: continue
                val entries = playlist.items
                    .map { it.toQueueEntry(playlist.name) }
                    .filter { it.hasSource }
                if (entries.isEmpty()) continue
                if (!seenKeys.add("${fromPin.id}:${playlist.id}")) continue
                out.add(
                    TrailLegTrigger(
                        trail = trail,
                        fromPin = fromPin,
                        toPin = toPin,
                        leg = leg,
                        playlist = playlist,
                        entries = entries
                    )
                )
            }
        }
        return out
    }

    /**
     * Resolves a spoken/typed "from [fromPlace] to [toPlace]" request to the saved between-pins
     * [TrailLegTrigger] connecting those two pins (matching pin place or title, exact match first).
     */
    fun findLegBetweenPlaces(
        fromPlace: String,
        toPlace: String,
        trails: List<SoundTrail>,
        pins: List<MusicPin>,
        playlists: List<Playlist>
    ): TrailLegTrigger? {
        val fromNeedle = fromPlace.trim().lowercase(Locale.ROOT)
        val toNeedle = toPlace.trim().lowercase(Locale.ROOT)
        if (fromNeedle.length < 2 || toNeedle.length < 2 || trails.isEmpty() || pins.isEmpty()) {
            return null
        }

        fun matchingPins(needle: String): List<MusicPin> {
            val exact = pins.filter { pin ->
                pin.place.trim().lowercase(Locale.ROOT) == needle ||
                    pin.title.trim().lowercase(Locale.ROOT) == needle
            }
            val partial = pins.filter { pin ->
                pin !in exact && (
                    pin.place.lowercase(Locale.ROOT).contains(needle) ||
                        pin.title.lowercase(Locale.ROOT).contains(needle)
                    )
            }
            return exact + partial
        }

        val fromPins = matchingPins(fromNeedle)
        val toPins = matchingPins(toNeedle)
        if (fromPins.isEmpty() || toPins.isEmpty()) return null

        // Direct forward legs first across all candidate pairs.
        val playlistsById = playlists.associateBy { it.id }
        for (fromPin in fromPins) {
            for (toPin in toPins) {
                if (fromPin.id == toPin.id) continue
                for (trail in trails) {
                    val direct = legBetween(trail, fromPin.id, toPin.id) ?: continue
                    val playlist = playlistsById[direct.playlistId] ?: continue
                    val entries = playlist.items
                        .map { it.toQueueEntry(playlist.name) }
                        .filter { it.hasSource }
                    if (entries.isNotEmpty()) {
                        return TrailLegTrigger(trail, fromPin, toPin, direct, playlist, entries)
                    }
                }
            }
        }
        // Fall back to reverse legs if the trail was saved in the opposite direction.
        for (fromPin in fromPins) {
            for (toPin in toPins) {
                if (fromPin.id == toPin.id) continue
                findLegBetweenPins(fromPin.id, toPin.id, trails, pins, playlists)?.let { return it }
            }
        }
        return null
    }

    private fun bearingCosine(from: GeoPoint, current: GeoPoint, target: GeoPoint): Double {
        val cosLat = kotlin.math.cos(Math.toRadians(current.latitude)).coerceAtLeast(0.01)
        val mx = (current.longitude - from.longitude) * cosLat
        val my = current.latitude - from.latitude
        val tx = (target.longitude - current.longitude) * cosLat
        val ty = target.latitude - current.latitude
        val mLen = kotlin.math.hypot(mx, my)
        val tLen = kotlin.math.hypot(tx, ty)
        if (mLen <= 1e-9 || tLen <= 1e-9) return 0.0
        return ((mx * tx + my * ty) / (mLen * tLen)).coerceIn(-1.0, 1.0)
    }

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
                val legs = ArrayList<TrailLeg>()
                val legArr = obj.optJSONArray("legs")
                if (legArr != null) {
                    for (j in 0 until legArr.length()) {
                        val legObj = legArr.optJSONObject(j) ?: continue
                        val fromId = legObj.optString("fromPinId", "").trim()
                        val toId = legObj.optString("toPinId", "").trim()
                        val plId = legObj.optString("playlistId", "").trim()
                        if (fromId.isNotEmpty() && toId.isNotEmpty() && plId.isNotEmpty()) {
                            legs.add(TrailLeg(fromPinId = fromId, toPinId = toId, playlistId = plId))
                        }
                    }
                }
                list.add(
                    SoundTrail(
                        id = id,
                        name = name,
                        note = obj.optString("note", "").trim(),
                        pinIds = pinIds,
                        createdAt = obj.optLong("createdAt", 0L),
                        legs = legs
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
            val legArr = JSONArray()
            for (leg in trail.legs) {
                if (leg.fromPinId.isNotBlank() && leg.toPinId.isNotBlank() && leg.playlistId.isNotBlank()) {
                    legArr.put(
                        JSONObject()
                            .put("fromPinId", leg.fromPinId)
                            .put("toPinId", leg.toPinId)
                            .put("playlistId", leg.playlistId)
                    )
                }
            }
            array.put(
                JSONObject()
                    .put("id", trail.id)
                    .put("name", trail.name)
                    .put("note", trail.note)
                    .put("pinIds", pinArr)
                    .put("createdAt", trail.createdAt)
                    .put("legs", legArr)
            )
        }
        prefs.edit().putString(KEY_TRAILS, array.toString()).apply()
    }

    companion object {
        private const val PREFS = "soundtrail_trails"
        private const val KEY_TRAILS = "trails"
    }
}
