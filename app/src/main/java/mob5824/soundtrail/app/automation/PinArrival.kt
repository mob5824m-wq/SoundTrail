package mob5824.soundtrail.app.automation

import android.content.Context
import org.json.JSONArray
import mob5824.soundtrail.app.assistant.AssistantAnswer
import mob5824.soundtrail.app.assistant.PlacePlaylistMatcher
import mob5824.soundtrail.app.assistant.toQueueEntry
import mob5824.soundtrail.app.data.AppSettingsPolicy
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.data.Playlist
import mob5824.soundtrail.app.data.SoundTrail
import mob5824.soundtrail.app.playback.QueueEntry
import mob5824.soundtrail.app.playback.toQueueEntry
import java.util.Locale

/**
 * Everything needed to either ask the listener if they want to play a place's playlist on arrival
 * or start playing it automatically when the pin was pre-approved.
 */
internal data class PinArrivalDecision(
    val clusterKey: String,
    val pin: MusicPin,
    val clusterPinIds: List<String>,
    val placeDisplay: String,
    val playlistLabel: String,
    val matchedSavedPlaylist: Boolean,
    val entries: List<QueueEntry>,
    val autoPlay: Boolean,
    val notificationTitle: String,
    val notificationBody: String
)

/** Result of evaluating one GPS fix against the listener's saved pins. */
internal data class PinArrivalEvaluation(
    val decision: PinArrivalDecision?,
    val insidePinIds: Set<String>
)

/**
 * Pure, Android-free arrival detection and place-playlist resolution for saved pins.
 *
 * Uses enter/exit hysteresis ([ARRIVAL_RADIUS_METERS] to enter, [EXIT_RADIUS_METERS] to leave)
 * plus a per-pin cooldown ([COOLDOWN_MS]) so indoor GPS drift never re-prompts while the listener
 * stays at the same place. Newly saved pins ([NEW_PIN_GRACE_MS]) seed as already-present so
 * dropping a pin where you are standing does not immediately ping you that you arrived.
 */
internal object PinArrivalPolicy {
    const val ARRIVAL_RADIUS_METERS = 120.0
    const val EXIT_RADIUS_METERS = 220.0
    const val CLUSTER_SPAN_METERS = 440.0
    const val RULE_COORDINATE_MATCH_METERS = 150.0
    const val COOLDOWN_MS = 30 * 60_000L
    const val NEW_PIN_GRACE_MS = 2 * 60_000L

    private val nonWord = Regex("[^a-z0-9'\\s]+")
    private val whitespace = Regex("\\s+")

    fun isGenericPlace(place: String): Boolean {
        val clean = place.trim()
        return clean.isEmpty() || clean.equals("Somewhere special", ignoreCase = true)
    }

    fun normalizePlace(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace('\u2019', '\'')
            .replace(nonWord, " ")
            .replace(whitespace, " ")
            .trim()

    /**
     * Groups [anchor] with co-located pins belonging to the same physical spot (same non-generic
     * place name within [CLUSTER_SPAN_METERS], or any pin within [ARRIVAL_RADIUS_METERS]).
     */
    fun clusterFor(anchor: MusicPin, allPins: List<MusicPin>): List<MusicPin> {
        val anchorNorm = if (isGenericPlace(anchor.place)) "" else normalizePlace(anchor.place)
        return allPins.filter { candidate ->
            if (candidate.id == anchor.id) {
                true
            } else {
                val dist = anchor.point.distanceTo(candidate.point)
                val sameNamedSpot = anchorNorm.isNotEmpty() &&
                    !isGenericPlace(candidate.place) &&
                    normalizePlace(candidate.place) == anchorNorm &&
                    dist <= CLUSTER_SPAN_METERS
                sameNamedSpot || dist <= ARRIVAL_RADIUS_METERS
            }
        }
    }

    fun clusterKeyFor(anchor: MusicPin): String =
        if (!isGenericPlace(anchor.place)) {
            "place:${normalizePlace(anchor.place)}:${anchor.id}"
        } else {
            "pin:${anchor.id}"
        }

    /**
     * Resolves the playlist to play when arriving at [pin], together with the notification title
     * and question/confirmation copy. Returns null only if no playable entry exists.
     */
    fun resolveForPin(
        pin: MusicPin,
        pins: List<MusicPin>,
        playlists: List<Playlist>,
        automations: List<AutomationRule> = emptyList(),
        trails: List<SoundTrail> = emptyList(),
        autoPlayOverride: Boolean? = null
    ): PinArrivalDecision? {
        val cluster = clusterFor(pin, pins)
        val clusterIds = cluster.map { it.id }.ifEmpty { listOf(pin.id) }
        val autoPlay = autoPlayOverride ?: cluster.any { it.autoPlayOnArrival }
        val namedPlace = !isGenericPlace(pin.place)
        val placeDisplay = if (namedPlace) pin.place.trim() else pin.title.trim().ifBlank { "Saved place" }

        val (playlistLabel, matchedSavedPlaylist, entries) = resolveEntries(
            pin = pin,
            cluster = cluster,
            pins = pins,
            playlists = playlists,
            automations = automations,
            trails = trails
        )
        if (entries.isEmpty()) return null

        val title = if (namedPlace) "Arrived at $placeDisplay" else "Arrived at your soundspot"
        val body = buildNotificationBody(
            namedPlace = namedPlace,
            placeDisplay = placeDisplay,
            pinTitle = pin.title.trim().ifBlank { "Untitled song" },
            playlistLabel = playlistLabel,
            matchedSavedPlaylist = matchedSavedPlaylist,
            songCount = entries.size,
            autoPlay = autoPlay
        )

        return PinArrivalDecision(
            clusterKey = clusterKeyFor(pin),
            pin = pin,
            clusterPinIds = clusterIds,
            placeDisplay = placeDisplay,
            playlistLabel = playlistLabel,
            matchedSavedPlaylist = matchedSavedPlaylist,
            entries = entries,
            autoPlay = autoPlay,
            notificationTitle = title,
            notificationBody = body
        )
    }

    /**
     * Evaluates a single GPS [location] fix against [pins], returning any due arrival decision
     * and the updated set of occupied pin IDs.
     */
    fun evaluate(
        location: GeoPoint?,
        pins: List<MusicPin>,
        playlists: List<Playlist>,
        automations: List<AutomationRule> = emptyList(),
        trails: List<SoundTrail> = emptyList(),
        previousInsidePinIds: Set<String>,
        nowMs: Long,
        lastFiredAt: (String) -> Long?,
        activePlayingMediaIds: Set<String> = emptySet()
    ): PinArrivalEvaluation {
        if (location == null || !location.isValid() || pins.isEmpty()) {
            return PinArrivalEvaluation(decision = null, insidePinIds = previousInsidePinIds)
        }

        val updatedInside = LinkedHashSet<String>()
        val freshCandidates = ArrayList<Pair<MusicPin, Double>>()

        for (pin in pins) {
            if (!pin.point.isValid()) continue
            val dist = location.distanceTo(pin.point)
            val ageMs = nowMs - pin.createdAt
            val justCreatedHere = dist <= EXIT_RADIUS_METERS && ageMs in 0L..NEW_PIN_GRACE_MS
            if (justCreatedHere) {
                updatedInside.add(pin.id)
                continue
            }
            if (pin.id in previousInsidePinIds) {
                if (dist <= EXIT_RADIUS_METERS) {
                    updatedInside.add(pin.id)
                }
                continue
            }
            if (dist <= ARRIVAL_RADIUS_METERS) {
                freshCandidates.add(pin to dist)
            }
        }

        if (freshCandidates.isEmpty()) {
            return PinArrivalEvaluation(decision = null, insidePinIds = updatedInside)
        }

        freshCandidates.sortBy { it.second }
        for ((candidate, _) in freshCandidates) {
            updatedInside.add(candidate.id)
        }

        val nearest = freshCandidates.first().first
        val cluster = clusterFor(nearest, pins)
        for (member in cluster) {
            updatedInside.add(member.id)
        }

        val inCooldown = cluster.any { member ->
            val firedAt = lastFiredAt(member.id)
            firedAt != null && nowMs - firedAt < COOLDOWN_MS
        }
        if (inCooldown) {
            return PinArrivalEvaluation(decision = null, insidePinIds = updatedInside)
        }

        val decision = resolveForPin(
            pin = nearest,
            pins = pins,
            playlists = playlists,
            automations = automations,
            trails = trails
        ) ?: return PinArrivalEvaluation(decision = null, insidePinIds = updatedInside)

        if (activePlayingMediaIds.isNotEmpty() &&
            decision.entries.any { it.mediaId in activePlayingMediaIds }
        ) {
            return PinArrivalEvaluation(decision = null, insidePinIds = updatedInside)
        }

        return PinArrivalEvaluation(decision = decision, insidePinIds = updatedInside)
    }

    private fun resolveEntries(
        pin: MusicPin,
        cluster: List<MusicPin>,
        pins: List<MusicPin>,
        playlists: List<Playlist>,
        automations: List<AutomationRule>,
        trails: List<SoundTrail>
    ): Triple<String, Boolean, List<QueueEntry>> {
        // 1. An automation rule explicitly anchored at these coordinates pointing to a playable playlist.
        val playlistsById = playlists.associateBy { it.id }
        val coordinatePlaylist = automations
            .filter { rule ->
                val target = rule.place
                target != null && target.distanceTo(pin.point) <= RULE_COORDINATE_MATCH_METERS
            }
            .sortedBy { it.place!!.distanceTo(pin.point) }
            .firstNotNullOfOrNull { rule ->
                val pl = playlistsById[rule.playlistId] ?: return@firstNotNullOfOrNull null
                val playable = pl.items.map { it.toQueueEntry(pl.name) }.filter { it.hasSource }
                if (playable.isNotEmpty()) pl.name to playable else null
            }
        if (coordinatePlaylist != null) {
            return Triple(coordinatePlaylist.first, true, coordinatePlaylist.second)
        }

        // 2. Named place match against saved playlists (by Playlist.place, rule name, or playlist name),
        //    Sound Trails, or all pins sharing that place name.
        if (!isGenericPlace(pin.place)) {
            val match = PlacePlaylistMatcher.match(
                destination = pin.place,
                playlists = playlists,
                automations = automations,
                pins = pins,
                trails = trails
            )
            if (match != null) {
                val playableHits = AssistantAnswer.playable(match.hits)
                if (playableHits.isNotEmpty()) {
                    if (match.isPlaylist) {
                        val entries = playableHits.map { it.toQueueEntry() }.filter { it.hasSource }
                        if (entries.isNotEmpty()) {
                            return Triple(match.sourceLabel, true, entries)
                        }
                    } else {
                        // Start with the exact pin the listener walked up to, then continue through
                        // the remaining songs matched for this place or trail.
                        val lead = pin.toQueueEntry()
                        val rest = playableHits
                            .map { it.toQueueEntry() }
                            .filter { it.hasSource && it.mediaId != lead.mediaId }
                        val ordered = if (lead.hasSource) listOf(lead) + rest else rest
                        if (ordered.isNotEmpty()) {
                            return Triple(match.sourceLabel, false, ordered)
                        }
                    }
                }
            }
        }

        // 3. Fallback: this pin first, followed by any co-located pins in the same spot cluster.
        val sortedCluster = listOf(pin) + cluster
            .filter { it.id != pin.id }
            .sortedBy { pin.point.distanceTo(it.point) }
        val fallbackEntries = sortedCluster.map { it.toQueueEntry() }.filter { it.hasSource }
        val fallbackLabel = if (!isGenericPlace(pin.place)) {
            pin.place.trim()
        } else {
            pin.title.trim().ifBlank { "Saved place" }
        }
        return Triple(fallbackLabel, false, fallbackEntries)
    }

    private fun buildNotificationBody(
        namedPlace: Boolean,
        placeDisplay: String,
        pinTitle: String,
        playlistLabel: String,
        matchedSavedPlaylist: Boolean,
        songCount: Int,
        autoPlay: Boolean
    ): String {
        val countWord = if (songCount == 1) "1 song" else "$songCount songs"
        if (autoPlay) {
            return when {
                matchedSavedPlaylist && !playlistLabel.equals(placeDisplay, ignoreCase = true) ->
                    "Playing \"$playlistLabel\" ($countWord) for $placeDisplay automatically."
                namedPlace && songCount > 1 ->
                    "Playing your $placeDisplay playlist ($countWord) automatically."
                namedPlace ->
                    "Playing \"$pinTitle\" for $placeDisplay automatically."
                songCount > 1 ->
                    "Playing this place's playlist ($countWord) automatically."
                else ->
                    "Playing \"$pinTitle\" automatically."
            }
        }
        return when {
            matchedSavedPlaylist && playlistLabel.equals(placeDisplay, ignoreCase = true) ->
                "Want to play your $placeDisplay playlist ($countWord)?"
            matchedSavedPlaylist ->
                "Want to play your \"$playlistLabel\" playlist for $placeDisplay ($countWord)?"
            namedPlace && songCount > 1 ->
                "Want to play your $placeDisplay playlist ($countWord)?"
            namedPlace ->
                "Want to play your $placeDisplay playlist (\"$pinTitle\")?"
            songCount > 1 ->
                "Want to play this place's playlist ($countWord, starting with \"$pinTitle\")?"
            else ->
                "Want to play this place's playlist (\"$pinTitle\")?"
        }
    }
}

/**
 * Persists ephemeral arrival occupancy and cooldown timestamps in `soundtrail_settings`
 * (deliberately excluded from backups and cloud sync so device-local GPS state stays local).
 */
internal class PinArrivalStateStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(AppSettingsPolicy.SETTINGS_PREFS, Context.MODE_PRIVATE)

    fun insidePinIds(): Set<String> {
        val raw = prefs.getString(KEY_INSIDE_PIN_IDS, null) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            val set = LinkedHashSet<String>(arr.length())
            for (i in 0 until arr.length()) {
                val id = arr.optString(i, "").trim()
                if (id.isNotEmpty()) set.add(id)
            }
            set
        }.getOrElse { emptySet() }
    }

    fun saveInsidePinIds(ids: Set<String>) {
        val arr = JSONArray()
        for (id in ids) {
            if (id.isNotBlank()) arr.put(id)
        }
        prefs.edit().putString(KEY_INSIDE_PIN_IDS, arr.toString()).apply()
    }

    fun markPresent(pinId: String) {
        if (pinId.isBlank()) return
        val updated = LinkedHashSet(insidePinIds())
        if (updated.add(pinId)) {
            saveInsidePinIds(updated)
        }
    }

    fun lastFiredAt(pinId: String): Long? =
        prefs.getLong("$KEY_FIRED_PREFIX$pinId", -1L).takeIf { it >= 0L }

    fun markFired(pinIds: Collection<String>, atMs: Long) {
        val editor = prefs.edit()
        for (id in pinIds) {
            if (id.isNotBlank()) {
                editor.putLong("$KEY_FIRED_PREFIX$id", atMs)
            }
        }
        editor.apply()
    }

    companion object {
        private const val KEY_INSIDE_PIN_IDS = "pin_arrival_inside_ids"
        private const val KEY_FIRED_PREFIX = "pin_arrival_fired:"
    }
}
