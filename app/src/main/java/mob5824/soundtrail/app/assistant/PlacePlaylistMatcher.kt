package mob5824.soundtrail.app.assistant

import mob5824.soundtrail.app.automation.AutomationRule
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.data.Playlist
import mob5824.soundtrail.app.data.SoundTrail
import mob5824.soundtrail.app.data.SoundTrailLogic
import java.util.Locale

/**
 * What matched when the listener said they are on their way to a place.
 *
 * [hits] are ready to queue directly in [mob5824.soundtrail.app.playback.PlaybackHub] and show in
 * the Ask tab's reply card.
 */
internal data class PlacePlaylistMatch(
    /** The matched place name as saved on the playlist/rule/pins, or the spoken destination. */
    val destination: String,
    /** Human-readable name of the playlist, trail, or place collection that will play. */
    val sourceLabel: String,
    /** True when the match came from a saved [Playlist], false when built from pins or a trail. */
    val isPlaylist: Boolean,
    val hits: List<AssistantHit>
)

/**
 * Matches a spoken destination ("gym", "work", "Central Park", or a saved pin's name) to the
 * listener's music for that destination — completely on-device, with no network required.
 *
 * Priority order:
 * 1. A playlist whose explicit [Playlist.place] matches the destination.
 * 2. An automation rule whose name matches the destination and points to an existing playlist.
 * 3. A playlist whose own name matches the destination.
 * 4. A Sound Trail whose name matches the destination.
 * 5. Saved pins whose [MusicPin.place] or [MusicPin.title] (pin name) matches the destination.
 */
internal object PlacePlaylistMatcher {

    private const val DEFAULT_PIN_PLACE = "Somewhere special"

    private data class ScoredPin(
        val pin: MusicPin,
        val placeScore: Int,
        val titleScore: Int
    ) {
        val bestScore: Int get() = maxOf(placeScore, titleScore)
    }

    private val nonWord = Regex("[^a-z0-9'\\s]+")
    private val whitespace = Regex("\\s+")
    private val fillerWords = setOf(
        "the", "my", "a", "an", "to", "at", "in", "for", "of", "on",
        "place", "spot", "pin", "pins", "soundspot", "soundspots",
        "playlist", "music", "songs", "tracks", "trip", "drive", "walk", "commute"
    )

    fun match(
        destination: String,
        playlists: List<Playlist>,
        automations: List<AutomationRule>,
        pins: List<MusicPin>,
        trails: List<SoundTrail> = emptyList()
    ): PlacePlaylistMatch? {
        val destRaw = destination.trim()
        val destTokens = meaningfulTokens(destRaw)
        val destNormalized = normalize(destRaw)
        if (destNormalized.isEmpty()) return null

        // 1. Playlists explicitly tagged with a matching place.
        val byExplicitPlace = bestScored(playlists) { playlist ->
            if (playlist.place.isBlank()) 0
            else score(playlist.place, destNormalized, destTokens)
        }
        if (byExplicitPlace != null) {
            return PlacePlaylistMatch(
                destination = byExplicitPlace.place.ifBlank { destRaw },
                sourceLabel = byExplicitPlace.name,
                isPlaylist = true,
                hits = hitsForPlaylist(byExplicitPlace)
            )
        }

        // 2. Automation rules whose name matches the destination and points to a real playlist.
        val playlistsById = playlists.associateBy { it.id }
        val ruleMatches = automations.mapNotNull { rule ->
            val playlist = playlistsById[rule.playlistId] ?: return@mapNotNull null
            val s = score(rule.name, destNormalized, destTokens)
            if (s > 0) Triple(rule, playlist, s) else null
        }.sortedWith(
            compareByDescending<Triple<AutomationRule, Playlist, Int>> { it.third }
                .thenByDescending { playableCount(it.second) }
        )
        ruleMatches.firstOrNull()?.let { (rule, playlist, _) ->
            return PlacePlaylistMatch(
                destination = rule.name.ifBlank { destRaw },
                sourceLabel = playlist.name,
                isPlaylist = true,
                hits = hitsForPlaylist(playlist)
            )
        }

        // 3. Playlists whose own name matches the destination ("Gym", "Beach", "Work commute").
        val byPlaylistName = bestScored(playlists) { playlist ->
            score(playlist.name, destNormalized, destTokens)
        }
        if (byPlaylistName != null) {
            return PlacePlaylistMatch(
                destination = destRaw,
                sourceLabel = byPlaylistName.name,
                isPlaylist = true,
                hits = hitsForPlaylist(byPlaylistName)
            )
        }

        // 4. Sound Trails whose name matches the destination.
        val matchedTrail = trails
            .mapNotNull { trail ->
                val s = score(trail.name, destNormalized, destTokens)
                if (s > 0) trail to s else null
            }
            .sortedByDescending { it.second }
            .firstOrNull()?.first
        if (matchedTrail != null) {
            val orderedPins = SoundTrailLogic.orderedPins(matchedTrail, pins)
            if (orderedPins.isNotEmpty()) {
                return PlacePlaylistMatch(
                    destination = destRaw,
                    sourceLabel = matchedTrail.name,
                    isPlaylist = false,
                    hits = orderedPins.map(::hitForPin)
                )
            }
        }

        // 5. Saved pins matching by place name or by the pin's own name (title).
        val scoredPins = pins.mapNotNull { pin ->
            val placeScore = if (isGenericPlace(pin.place)) 0 else score(pin.place, destNormalized, destTokens)
            val titleScore = score(pin.title, destNormalized, destTokens)
            if (placeScore > 0 || titleScore > 0) ScoredPin(pin, placeScore, titleScore) else null
        }
        if (scoredPins.isNotEmpty()) {
            val hasExactPlaceMatch = scoredPins.any { it.placeScore >= 92 }
            val filteredPins = if (hasExactPlaceMatch) {
                // When pins exist explicitly at that named place, include them alongside any pin
                // whose own name is also an exact match — without pulling in unrelated pins that
                // merely share one word in a multi-word song title elsewhere.
                scoredPins.filter { it.placeScore > 0 || it.titleScore >= 92 }
            } else {
                scoredPins
            }.sortedWith(
                compareByDescending<ScoredPin> { it.bestScore }
                    .thenByDescending { it.placeScore }
                    .thenByDescending { it.pin.createdAt }
            )

            val top = filteredPins.first()
            val destinationLabel: String
            val sourceLabel: String
            if (top.placeScore >= top.titleScore && top.placeScore > 0) {
                val placeLabel = top.pin.place.trim().ifBlank { destRaw }
                destinationLabel = placeLabel
                sourceLabel = placeLabel
            } else {
                val pinName = top.pin.title.trim().ifBlank { destRaw }
                destinationLabel = if (top.titleScore >= 92 || filteredPins.size == 1) pinName else destRaw
                val distinctPlaces = filteredPins
                    .mapNotNull { candidate ->
                        val cleanPlace = candidate.pin.place.trim()
                        if (isGenericPlace(cleanPlace)) null else cleanPlace
                    }
                    .distinctBy { normalize(it) }
                sourceLabel = when {
                    distinctPlaces.size == 1 -> distinctPlaces.single()
                    filteredPins.size == 1 -> pinName
                    top.titleScore >= 92 -> pinName
                    else -> "your saved pins"
                }
            }
            return PlacePlaylistMatch(
                destination = destinationLabel,
                sourceLabel = sourceLabel,
                isPlaylist = false,
                hits = filteredPins.map { hitForPin(it.pin) }
            )
        }

        return null
    }

    /** Spoken and visual reply for a destination request. */
    fun replySentence(destination: String, match: PlacePlaylistMatch?): String {
        if (match == null) {
            return "No playlist or pins found for \"$destination\". Set a place on a playlist " +
                "in Lists, or name a playlist or pin after that place."
        }
        val playable = AssistantAnswer.playable(match.hits)
        if (playable.isEmpty()) {
            return "Found ${match.sourceLabel} for ${match.destination}, but it has no playable songs yet."
        }
        val count = playable.size
        val unit = if (count == 1) "song" else "songs"
        return if (match.isPlaylist) {
            "On your way to ${match.destination} — playing ${match.sourceLabel} ($count $unit)."
        } else {
            "On your way to ${match.destination} — playing $count $unit from ${match.sourceLabel}."
        }
    }

    /**
     * Up to [limit] distinct place shortcuts shown as quick chips on the Ask tab so the listener
     * can also tap "On my way to …" without typing or speaking.
     */
    fun quickDestinations(
        playlists: List<Playlist>,
        automations: List<AutomationRule>,
        pins: List<MusicPin>,
        limit: Int = 6
    ): List<String> {
        val out = ArrayList<String>(limit)
        val seen = HashSet<String>()

        fun addIfNew(raw: String) {
            val clean = raw.trim()
            if (clean.isBlank() || out.size >= limit) return
            val key = normalize(clean)
            if (key.isNotEmpty() && seen.add(key)) {
                out.add(clean)
            }
        }

        for (playlist in playlists) {
            if (playlist.place.isNotBlank()) addIfNew(playlist.place)
        }
        val playlistIds = playlists.mapTo(HashSet()) { it.id }
        for (rule in automations) {
            if (rule.playlistId in playlistIds && rule.name.isNotBlank()) {
                addIfNew(rule.name)
            }
        }
        for (pin in pins) {
            if (!isGenericPlace(pin.place)) {
                addIfNew(pin.place)
            }
        }
        return out
    }

    private fun isGenericPlace(place: String): Boolean {
        val clean = place.trim()
        return clean.isEmpty() || clean.equals(DEFAULT_PIN_PLACE, ignoreCase = true)
    }

    private fun bestScored(playlists: List<Playlist>, scorer: (Playlist) -> Int): Playlist? =
        playlists
            .mapNotNull { playlist ->
                val s = scorer(playlist)
                if (s > 0) playlist to s else null
            }
            .sortedWith(
                compareByDescending<Pair<Playlist, Int>> { it.second }
                    .thenByDescending { playableCount(it.first) }
                    .thenByDescending { it.first.createdAt }
            )
            .firstOrNull()?.first

    private fun playableCount(playlist: Playlist): Int =
        playlist.items.count { !it.url.isNullOrBlank() || !it.localFile.isNullOrBlank() }

    private fun hitsForPlaylist(playlist: Playlist): List<AssistantHit> =
        playlist.items.map { item ->
            val offline = if (item.localFile.isNullOrBlank()) null else "Offline copy"
            val detail = listOfNotNull(offline, playlist.name.takeIf { it.isNotBlank() })
                .joinToString(" · ")
                .ifBlank { "Your library" }
            AssistantHit(
                title = item.title.ifBlank { "Untitled song" },
                artist = item.artist,
                provider = item.provider,
                detail = detail,
                itemId = item.id,
                url = item.url,
                localFile = item.localFile
            )
        }

    private fun hitForPin(pin: MusicPin): AssistantHit = AssistantHit(
        title = pin.title.ifBlank { "Untitled song" },
        artist = pin.artist,
        provider = pin.provider,
        detail = pin.place.ifBlank { "Saved place" },
        itemId = pin.id,
        url = pin.url.takeIf(String::isNotBlank)
    )

    private fun score(candidateRaw: String, destNormalized: String, destTokens: List<String>): Int {
        val candidateNorm = normalize(candidateRaw)
        if (candidateNorm.isEmpty()) return 0
        if (candidateNorm == destNormalized) return 100

        val candidateTokens = meaningfulTokens(candidateRaw)
        val candTokenStr = candidateTokens.joinToString(" ")
        val destTokenStr = destTokens.joinToString(" ")
        if (candTokenStr.isNotEmpty() && candTokenStr == destTokenStr) return 95

        val candCompact = candidateTokens.joinToString("")
        val destCompact = destTokens.joinToString("")
        if (candCompact.length >= 4 && candCompact == destCompact) return 92

        val candidateWords = candidateNorm.split(' ').filter { it.isNotBlank() }
        if (destTokens.isNotEmpty() && destTokens.all { dt -> candidateWords.any { cw -> wordMatches(cw, dt) } }) {
            return if (
                candidateNorm.startsWith(destNormalized) ||
                (candidateWords.isNotEmpty() && wordMatches(candidateWords.first(), destTokens.first()))
            ) 80 else 70
        }
        val destWords = destNormalized.split(' ').filter { it.isNotBlank() }
        if (candidateTokens.isNotEmpty() && candidateTokens.all { ct -> destWords.any { dw -> wordMatches(dw, ct) } }) {
            return 55
        }
        return 0
    }

    /**
     * Matches whole words and simple `-s` / `-es` plurals without matching inner substrings
     * ("work" inside "fireworks", "gym" inside "gymnopedie", or "us" inside "campus").
     */
    private fun wordMatches(a: String, b: String): Boolean {
        if (a == b) return true
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        if (shorter.length < 3 || longer.length - shorter.length > 2) return false
        if (longer == "${shorter}s") return true
        return shorter.length >= 4 && longer == "${shorter}es"
    }

    private fun normalize(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace('\u2019', '\'')
            .replace(nonWord, " ")
            .replace(whitespace, " ")
            .trim()

    private fun meaningfulTokens(raw: String): List<String> {
        val all = normalize(raw).split(' ').filter { it.isNotBlank() }
        val filtered = all.filterNot { it in fillerWords }
        return if (filtered.isNotEmpty()) filtered else all
    }
}
