package mob5824.soundtrail.app.ui

import mob5824.soundtrail.app.integrations.TrackResult
import java.util.Locale

/**
 * Pure filtering, ranking, and query-cache helpers for the pin editor's live YouTube Music
 * dropdown.
 *
 * Kept free of Android and Compose types so every narrowing edge case — instant local refinement
 * while typing, typo-corrected YouTube Music responses, deduplication, and cache fallback — is
 * covered by JVM unit tests.
 */
internal object PinSongPicker {

    /** Minimum non-whitespace characters before automatically querying YouTube Music. */
    const val MIN_QUERY_LENGTH = 2

    /** Typing pause before issuing a fresh InnerTube search request. */
    const val DEBOUNCE_MS = 450L

    /** Maximum number of songs shown at once in the inline dropdown. */
    const val MAX_DROPDOWN_RESULTS = 8

    /** Cap on in-memory session cache entries inside a single editor visit. */
    const val MAX_CACHED_QUERIES = 16

    private val whitespace = Regex("\\s+")

    /** Normalizes whitespace and caps length to match YouTubeMusicService's search limit. */
    fun normalizeQuery(raw: String): String =
        raw.trim().replace(whitespace, " ").take(120)

    /** Lowercase cache key for a normalized query. */
    fun cacheKey(raw: String): String = normalizeQuery(raw).lowercase(Locale.ROOT)

    /** True when [query] is long enough to trigger an automatic YouTube Music search. */
    fun shouldAutoSearch(query: String): Boolean = normalizeQuery(query).length >= MIN_QUERY_LENGTH

    /**
     * Picks the best cached candidate list to narrow locally while a fresh query is debouncing or
     * in flight.
     *
     * Prefers an exact cache hit, then the longest cached prefix of [query], and otherwise falls
     * back to the most recently fetched list so the dropdown narrows smoothly as the user types.
     */
    fun bestCachedCandidates(
        query: String,
        cache: Map<String, List<TrackResult>>,
        fallbackCandidates: List<TrackResult>,
        fallbackQuery: String
    ): Pair<List<TrackResult>, String> {
        val key = cacheKey(query)
        if (key.isEmpty()) return emptyList<TrackResult>() to ""

        cache[key]?.let { return it to key }

        var bestKey = ""
        var bestList: List<TrackResult>? = null
        for ((cachedKey, tracks) in cache) {
            if (tracks.isEmpty() || cachedKey.isEmpty()) continue
            val related = key.startsWith(cachedKey) || cachedKey.startsWith(key)
            if (related && cachedKey.length > bestKey.length) {
                bestKey = cachedKey
                bestList = tracks
            }
        }
        if (bestList != null) {
            return bestList to bestKey
        }
        return fallbackCandidates to cacheKey(fallbackQuery)
    }

    /**
     * Narrows and ranks [candidates] for [query].
     *
     * - When [fetchedForQuery] differs from [query] (the user kept typing while the next YouTube
     *   Music search is debouncing or in flight), only tracks whose title + artist contain every
     *   typed word are kept so the dropdown narrows immediately on each keystroke.
     * - When [fetchedForQuery] matches [query], every candidate returned by YouTube Music stays
     *   eligible (preserving typo-corrected server matches), while tracks whose title or artist
     *   match the typed words rank ahead of looser matches.
     */
    fun narrow(
        candidates: List<TrackResult>,
        query: String,
        fetchedForQuery: String,
        limit: Int = MAX_DROPDOWN_RESULTS
    ): List<TrackResult> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()
        val normalized = normalizeQuery(query)
        if (normalized.isEmpty()) return emptyList()

        val loweredQuery = normalized.lowercase(Locale.ROOT)
        val words = loweredQuery.split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()

        val exactFetch = loweredQuery == cacheKey(fetchedForQuery)
        val deduped = candidates.distinctBy { it.url }

        val scored = ArrayList<ScoredTrack>(deduped.size)
        for (index in deduped.indices) {
            val track = deduped[index]
            val titleLower = track.title.lowercase(Locale.ROOT)
            val artistLower = track.artist.lowercase(Locale.ROOT)
            val haystack = "$titleLower $artistLower"
            val matchesAllWords = words.all { haystack.contains(it) }

            if (!matchesAllWords && !exactFetch) continue

            val score = scoreTrack(
                titleLower = titleLower,
                artistLower = artistLower,
                loweredQuery = loweredQuery,
                words = words,
                matchesAllWords = matchesAllWords
            )
            scored.add(ScoredTrack(track = track, score = score, originalIndex = index))
        }

        scored.sortWith(
            compareByDescending<ScoredTrack> { it.score }
                .thenBy { it.originalIndex }
        )

        return scored.take(limit).map { it.track }
    }

    /** Formats a track duration in `m:ss`, or null when unknown. */
    fun formatDuration(durationMs: Long?): String? {
        if (durationMs == null || durationMs <= 0L) return null
        val totalSeconds = durationMs / 1_000L
        if (totalSeconds <= 0L) return null
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%d:%02d", minutes, seconds)
    }

    private data class ScoredTrack(
        val track: TrackResult,
        val score: Int,
        val originalIndex: Int
    )

    private fun scoreTrack(
        titleLower: String,
        artistLower: String,
        loweredQuery: String,
        words: List<String>,
        matchesAllWords: Boolean
    ): Int {
        var score = 0
        if (titleLower == loweredQuery) score += 100
        else if (titleLower.startsWith(loweredQuery)) score += 60
        else if (titleLower.contains(loweredQuery)) score += 35

        if (matchesAllWords) score += 40

        var titleWordHits = 0
        var artistWordHits = 0
        val titleTokens = titleLower.split(' ')
        for (word in words) {
            if (titleLower.contains(word)) {
                titleWordHits += 1
                if (titleTokens.any { it.startsWith(word) }) {
                    score += 8
                }
            }
            if (artistLower.contains(word)) {
                artistWordHits += 1
            }
        }
        score += titleWordHits * 12 + artistWordHits * 6
        return score
    }
}
