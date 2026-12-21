package mob5824.soundtrail.app.assistant

import mob5824.soundtrail.app.integrations.YouTubeMusicCollection
import mob5824.soundtrail.app.mood.TasteBias
import mob5824.soundtrail.app.mood.TrackMoodTags
import mob5824.soundtrail.app.taste.TasteProfile
import java.util.Locale

/**
 * On-device mood & YouTube Music community-playlist suggestion for a spoken or named destination
 * (e.g. "I'm going to church" -> worship music).
 *
 * Kept strictly on-device with no network calls or coordinates: it reads only the destination
 * words the listener spoke or typed.
 */
internal data class LocationMoodSuggestion(
    /** The cleaned destination label as spoken (e.g. "church", "the gym"). */
    val destination: String,
    /** Human-readable music vibe shown in the reply (e.g. "worship music"). */
    val moodLabel: String,
    /** Primary search query for YouTube Music community playlists. */
    val playlistQuery: String,
    /** Backup community playlist queries if the primary search returns no playable list. */
    val fallbackQueries: List<String> = emptyList(),
    /** Mood-vocabulary tags associated with this place vibe, for local taste ranking. */
    val moodTags: List<String> = emptyList()
)

internal object LocationMoodMapper {

    private data class PlaceMoodRule(
        val moodLabel: String,
        val playlistQuery: String,
        val fallbackQueries: List<String>,
        val moodTags: List<String>,
        val phrases: List<String>,
        val keywords: List<String>
    )

    private val nonWord = Regex("[^a-z0-9'\\s]+")
    private val whitespace = Regex("\\s+")

    private val rules: List<PlaceMoodRule> = listOf(
        PlaceMoodRule(
            moodLabel = "worship music",
            playlistQuery = "worship music",
            fallbackQueries = listOf("contemporary christian worship", "gospel worship"),
            moodTags = listOf("soul", "acoustic", "calm", "piano"),
            phrases = listOf("bible study", "sunday service", "youth group", "prayer meeting", "worship night"),
            keywords = listOf(
                "church", "chapel", "cathedral", "parish", "sanctuary", "mass", "worship",
                "gospel", "temple", "synagogue", "mosque", "shrine", "abbey", "ministry", "sermon"
            )
        ),
        PlaceMoodRule(
            moodLabel = "workout music",
            playlistQuery = "workout hype",
            fallbackQueries = listOf("gym motivation", "cardio workout"),
            moodTags = listOf("edm", "hiphop", "workout", "bass", "dance"),
            phrases = listOf("the gym", "weight room", "spin class", "crossfit", "lifting weights"),
            keywords = listOf(
                "gym", "workout", "fitness", "crossfit", "pilates", "cardio", "weights",
                "treadmill", "track", "training", "boxing", "rec"
            )
        ),
        PlaceMoodRule(
            moodLabel = "focus music",
            playlistQuery = "lofi study focus",
            fallbackQueries = listOf("instrumental focus", "deep work ambient"),
            moodTags = listOf("lofi", "instrumental", "ambient", "piano", "study"),
            phrases = listOf("study hall", "the office", "the library", "computer lab", "co working"),
            keywords = listOf(
                "work", "office", "library", "school", "college", "university", "campus",
                "class", "lecture", "study", "desk", "lab", "coworking"
            )
        ),
        PlaceMoodRule(
            moodLabel = "coffeehouse music",
            playlistQuery = "coffee shop acoustic",
            fallbackQueries = listOf("chill indie cafe", "coffeehouse jazz"),
            moodTags = listOf("acoustic", "jazz", "chill", "lofi", "soft"),
            phrases = listOf("coffee shop", "tea house", "book store", "book shop", "record store"),
            keywords = listOf("cafe", "coffee", "coffeehouse", "bakery", "bookstore", "bistro", "roastery")
        ),
        PlaceMoodRule(
            moodLabel = "chill outdoor music",
            playlistQuery = "chill acoustic nature",
            fallbackQueries = listOf("sunny indie chill", "feel good acoustic"),
            moodTags = listOf("acoustic", "chill", "summer", "folk", "soft"),
            phrases = listOf("the beach", "the park", "the lake", "state park", "national park", "botanical garden"),
            keywords = listOf(
                "beach", "ocean", "coast", "lake", "river", "park", "trail", "hike",
                "hiking", "woods", "forest", "mountain", "mountains", "camp", "camping",
                "garden", "picnic", "boardwalk", "pier"
            )
        ),
        PlaceMoodRule(
            moodLabel = "calming music",
            playlistQuery = "calm relaxing piano",
            fallbackQueries = listOf("peaceful ambient", "soothing instrumental"),
            moodTags = listOf("calm", "ambient", "piano", "soft", "instrumental"),
            phrases = listOf("doctor's office", "doctors office", "urgent care", "physical therapy", "vet clinic"),
            keywords = listOf(
                "hospital", "doctor", "dentist", "clinic", "therapy", "therapist",
                "pharmacy", "spa", "massage", "yoga", "meditation", "sauna"
            )
        ),
        PlaceMoodRule(
            moodLabel = "party music",
            playlistQuery = "party dance hits",
            fallbackQueries = listOf("upbeat club mix", "friday night party"),
            moodTags = listOf("dance", "pop", "edm", "hiphop", "club"),
            phrases = listOf("night out", "house party", "block party", "happy hour", "game night"),
            keywords = listOf("party", "club", "bar", "pub", "lounge", "festival", "concert", "tailgate", "bowling")
        ),
        PlaceMoodRule(
            moodLabel = "road trip music",
            playlistQuery = "road trip sing along",
            fallbackQueries = listOf("driving feel good", "highway cruise"),
            moodTags = listOf("pop", "rock", "upbeat", "feelgood"),
            phrases = listOf("road trip", "the airport", "train station", "bus station", "long drive"),
            keywords = listOf("airport", "flight", "station", "highway", "roadtrip", "downtown", "city")
        ),
        PlaceMoodRule(
            moodLabel = "date night music",
            playlistQuery = "romantic dinner rnb",
            fallbackQueries = listOf("smooth jazz dinner", "date night soul"),
            moodTags = listOf("romantic", "rnb", "soul", "jazz", "slow"),
            phrases = listOf("date night", "dinner date", "fine dining", "wine bar"),
            keywords = listOf("date", "dinner", "restaurant", "steakhouse", "winery", "rooftop")
        ),
        PlaceMoodRule(
            moodLabel = "relaxing music",
            playlistQuery = "chill evening relax",
            fallbackQueries = listOf("mellow unwind", "cozy acoustic"),
            moodTags = listOf("calm", "chill", "mellow", "acoustic", "soft"),
            phrases = listOf("my house", "my apartment", "the couch", "bed"),
            keywords = listOf("home", "house", "apartment", "dorm", "bedroom", "sleep")
        ),
        PlaceMoodRule(
            moodLabel = "upbeat errand music",
            playlistQuery = "feel good pop upbeat",
            fallbackQueries = listOf("happy indie pop", "sunny pop hits"),
            moodTags = listOf("pop", "upbeat", "feelgood", "dance"),
            phrases = listOf("grocery store", "the store", "the mall", "farmer's market", "farmers market"),
            keywords = listOf("grocery", "groceries", "supermarket", "store", "mall", "market", "shopping", "errands", "laundromat")
        )
    )

    /**
     * Resolves a spoken or named [destination] (such as "church", "cherch", "the gym", or
     * "Grace Chapel") into a [LocationMoodSuggestion], or null when no known place vibe matches.
     */
    fun forDestination(destination: String): LocationMoodSuggestion? {
        val clean = destination.trim()
        val normalized = normalize(clean)
        if (normalized.isEmpty()) return null
        val tokens = normalized.split(' ').filter { it.isNotBlank() }

        // 1. Exact multi-word phrase match first.
        for (rule in rules) {
            if (rule.phrases.any { phrase -> normalized.contains(phrase) }) {
                return suggestionFor(clean, rule)
            }
        }

        // 2. Exact single-word keyword match.
        for (rule in rules) {
            if (tokens.any { token -> token in rule.keywords }) {
                return suggestionFor(clean, rule)
            }
        }

        // 3. Typo-tolerant match (edit distance <= 1 for 5+ char words, e.g. "cherch" -> "church").
        for (rule in rules) {
            val fuzzyHit = tokens.any { token ->
                token.length >= 5 && rule.keywords.any { kw ->
                    kw.length >= 5 && editDistanceAtMostOne(token, kw)
                }
            }
            if (fuzzyHit) {
                return suggestionFor(clean, rule)
            }
        }

        return null
    }

    private fun suggestionFor(destination: String, rule: PlaceMoodRule): LocationMoodSuggestion =
        LocationMoodSuggestion(
            destination = destination,
            moodLabel = rule.moodLabel,
            playlistQuery = rule.playlistQuery,
            fallbackQueries = rule.fallbackQueries,
            moodTags = rule.moodTags
        )

    private fun normalize(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace('\u2019', '\'')
            .replace(nonWord, " ")
            .replace(whitespace, " ")
            .trim()

    /** True when [a] and [b] differ by at most one substitution, insertion, or deletion. */
    internal fun editDistanceAtMostOne(a: String, b: String): Boolean {
        if (a == b) return true
        val diff = kotlin.math.abs(a.length - b.length)
        if (diff > 1) return false
        var i = 0
        var j = 0
        var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) {
                i++
                j++
            } else {
                edits++
                if (edits > 1) return false
                when {
                    a.length > b.length -> i++
                    b.length > a.length -> j++
                    else -> {
                        i++
                        j++
                    }
                }
            }
        }
        if (i < a.length || j < b.length) edits++
        return edits <= 1
    }
}

/**
 * Applies the listener's strictly local [TasteProfile] to Ask & Mood-by-Location results.
 *
 * Taste tilts — it never overrides the explicit request, and answers never leave the device:
 * searches still use the requested topic/destination, and this ranker only re-orders returned
 * candidates locally by up to [TasteProfile.strength] (12%).
 */
internal object TasteAskRanker {

    /**
     * Re-orders YouTube Music community playlists locally so playlists whose title or curator
     * aligns with the listener's [taste] (genres, tags, favorite artists, or energy bias) gently
     * rise to the top without replacing the top relevance tier when taste has no signal.
     */
    fun rankCommunityPlaylists(
        playlists: List<YouTubeMusicCollection>,
        taste: TasteProfile?
    ): List<YouTubeMusicCollection> {
        if (playlists.size <= 1 || taste == null || (taste.isEmpty && taste.artists.isEmpty())) {
            return playlists
        }
        val denom = maxOf(10, playlists.size).toDouble()
        return playlists.mapIndexed { index, collection ->
            // Gentle position decay (~0.033 per slot for <=10 results) so taste's <=0.12 tilt
            // can promote a close match within the top tier without overriding an exact top hit.
            val base = 0.88 - (index / denom) * 0.33
            val tilted = scoreTextWithTaste(
                base = base,
                title = collection.title,
                artistOrAuthor = collection.author,
                taste = taste
            )
            collection to tilted
        }.sortedByDescending { it.second }.map { it.first }
    }

    /**
     * Re-orders [AssistantHit] tracks locally using [taste] (favorite artists and genre/energy
     * leanings), keeping the adjustment bounded by [TasteProfile.strength].
     */
    fun rankHits(hits: List<AssistantHit>, taste: TasteProfile?): List<AssistantHit> {
        if (hits.size <= 1 || taste == null || (taste.isEmpty && taste.artists.isEmpty())) {
            return hits
        }
        val denom = maxOf(10, hits.size).toDouble()
        return hits.mapIndexed { index, hit ->
            val base = 0.88 - (index / denom) * 0.33
            val tilted = scoreTextWithTaste(
                base = base,
                title = hit.title,
                artistOrAuthor = hit.artist,
                taste = taste
            )
            hit to tilted
        }.sortedByDescending { it.second }.map { it.first }
    }

    private fun scoreTextWithTaste(
        base: Double,
        title: String,
        artistOrAuthor: String,
        taste: TasteProfile
    ): Double {
        val combined = "$title $artistOrAuthor".lowercase(Locale.ROOT)
        val inferred = TrackMoodTags.fromText(title, artistOrAuthor)
        var score = TasteBias.score(
            base = base,
            taste = taste,
            songTags = inferred.tags,
            valence = inferred.valence,
            energy = inferred.energy
        )
        val artistMatch = taste.artists.any { fav ->
            val clean = fav.trim().lowercase(Locale.ROOT)
            clean.length >= 2 && combined.contains(clean)
        }
        if (artistMatch) {
            score = (score + taste.strength).coerceAtMost(1.0)
        }
        return score
    }
}
