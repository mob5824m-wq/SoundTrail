package mob5824.soundtrail.app.assistant

import mob5824.soundtrail.app.integrations.MusicProvider

/**
 * A "find me music that fits this" request: the words that describe the feeling, and the service
 * to look on when one was named. This is the shape the Mood tab sends to a model, so a listener
 * who types or says it in the Ask tab is asking the same question the card asks.
 */
internal data class MoodFindRequest(
    /** The description of how they feel, with the request and the service taken off it. */
    val text: String,
    /** Where they asked for it to be found, or null when they left it to the app. */
    val provider: MusicProvider? = null
)

/**
 * A spoken or typed route between two places: "I'm going from Home to Work".
 *
 * Kept distinct from single-destination phrases so SoundTrail can play the between-pins
 * driving playlist for that specific leg rather than only the arrival spot's music.
 */
internal data class RouteRequest(
    val from: String,
    val to: String
)

/**
 * What a spoken request means, once the command words are off it.
 *
 * A dictation is a sentence: "hey soundtrail, can you play Sunsets by the XX on Jellyfin".
 * [query] is what is left for a search, [title] and [artist] are filled in when the listener
 * named both, [provider] when they said where to look, and [mood] is true when they described a
 * feeling instead of a song.
 */
internal data class AssistantRequest(
    /** The words to look for, with the command and the "on <app>" tail removed. */
    val query: String,
    val title: String? = null,
    val artist: String? = null,
    val provider: MusicProvider? = null,
    /** True when this is a description of how the listener feels, not a song to look for. */
    val mood: Boolean = false,
    /**
     * The request without the "on <app>" tail but with every command word still in it — the
     * words as they were said, which a search that found nothing can fall back on.
     */
    val spoken: String = ""
) {
    /**
     * The phrase a search should be given: the artist first when the request named one, since
     * "the xx sunsets" finds the song where "sunsets" alone finds covers of it.
     */
    val phrase: String
        get() = listOfNotNull(artist, title).joinToString(" ").ifBlank { query }
}

/**
 * Turns what was said into something to search for.
 *
 * This is deliberately on-device and rule-based: it runs in the moment, it needs no connection
 * and no account, it cannot leak a voice recording, and it behaves the same for a listener who
 * has never configured a model. The only licence it takes is with "play": a bare command verb is
 * dropped only when at least two words follow it, so "play Sunsets" keeps its song name instead
 * of searching for a lonely "Sunsets" — and a stray "play" in a search phrase costs nothing.
 */
internal object AssistantParser {

    /**
     * Command words, longest first so that "i want to hear" is taken off before "i want".
     * Everything after the command is the song.
     */
    private val leadIns = listOf(
        "hey sound trail", "ok sound trail", "okay sound trail", "sound trail",
        "hey soundtrail", "ok soundtrail", "okay soundtrail", "soundtrail",
        "can you ", "could you ", "would you ", "can i hear ",
        "i want to hear ", "i wanna hear ", "i want to listen to ", "i would like to hear ",
        "i'd like to hear ", "i want to play ", "let's hear ", "lets hear ",
        "please play ", "please put on ", "please queue ",
        "search for ", "search ", "look up ", "find me ", "find ",
        "play me ", "play some ", "play us ", "play ",
        "put on ", "throw on ", "queue up ", "queue ", "start playing ", "start ",
        "give me ", "get me ", "show me "
    )

    /**
     * Where the listener said to look.
     *
     * Recognized names map to a provider; an unrecognized "on X" is left alone so a song title
     * that happens to end in "on ..." is not mangled.
     */
    private val providerHints = listOf(
        "jellyfin" to MusicProvider.JELLYFIN,
        "youtube music" to MusicProvider.YOUTUBE_MUSIC,
        "yt music" to MusicProvider.YOUTUBE_MUSIC,
        "ytmusic" to MusicProvider.YOUTUBE_MUSIC,
        "youtube" to MusicProvider.YOUTUBE_MUSIC
    )

    /**
     * The phrases that make a request a feeling rather than a song. They are all things a person
     * says about a mood, not titles: a request containing "by" is a song request even if it also
     * says "vibes", because "vibes by kygo" is a track.
     */
    private val moodCues = listOf(
        "mood", "vibe", "vibes", "feel like", "i feel", "i'm feeling", "im feeling",
        "music for", "mix for", "something to play", "songs that", "something chill",
        "something upbeat", "something calm", "set the mood", "background music",
        "put me in the mood", "make me a mix", "build a mix"
    )

    /** "find music", "find me some music" — the lead of a request for a feeling. */
    private val findMusicLead = Regex(
        "^\\s*(?:please\\s+)?find\\s+(?:(?:me|us|some|any)\\s+){0,2}music\\b",
        RegexOption.IGNORE_CASE
    )

    /**
     * "on Jellyfin / on YouTube Music" in such a request: the place to look. It may sit right
     * after the lead — the commonest shape by far — or at the end, so the pattern is anchored on
     * either a space or the start of what is left.
     */
    private val findMusicProvider = Regex(
        "(?:^|\\s+)on\\s+(jellyfin|youtube\\s+music|yt\\s+music|ytmusic|youtube)\\b",
        RegexOption.IGNORE_CASE
    )

    /**
     * What joins the request to the words: "that fits", "which suits", "to match", or a plain
     * "for". Removed before the feeling is read, so the mood engine is handed the feeling and
     * not the grammar around it.
     */
    private val findMusicFits = Regex(
        "^\\s*(?:(?:that|which|to)\\s+)?(?:fits?|matches?|suits?|goes\\s+with)\\b\\s*:?\\s*",
        RegexOption.IGNORE_CASE
    )

    /** "find music for a slow morning": nothing joins the two halves but the word "for". */
    private val findMusicFor = Regex("^\\s*for\\s+", RegexOption.IGNORE_CASE)

    /**
     * "the song …", "the track …" said before a title. The article is what makes it safe: the
     * bare words are only dropped when a title still has two words to stand on, so "Song 2"
     * keeps its name.
     */
    private val songWords = listOf("the song ", "the track ", "the tune ")
    private val bareSongWords = listOf("song ", "track ", "tune ")

    /** "on Jellyfin / on YouTube Music" at the end of a request, and the space before it. */
    private val onProviderSuffix = Regex(
        "\\s+on\\s+(jellyfin|youtube\\s+music|yt\\s+music|ytmusic|youtube)\\s*$",
        RegexOption.IGNORE_CASE
    )

    /** How a listener gives an artist in speech: "Sunsets by the XX". */
    private val bySplit = Regex("\\s+by\\s+", RegexOption.IGNORE_CASE)

    /** Optional wake words ("Sound Trail" or "SoundTrail") stripped before checking destination or playlist phrases. */
    private val wakePrefix = Regex(
        "^(?:(?:hey|ok|okay|hi)\\s+)?sound\\s*-?\\s*trails?\\b[\\s,:;-]*",
        RegexOption.IGNORE_CASE
    )

    private const val SUBJECT_PREFIX =
        "(?:(?:i(?:'m|\\s+am)|im|we(?:'re|\\s+are)|were|i|we)\\s+)?"

    private val routePatterns = listOf(
        Regex(
            "^${SUBJECT_PREFIX}(?:on\\s+(?:my|our)\\s+way|heading|headed|going|driving|walking|running|biking|cycling|riding|commuting|travelling|traveling|leaving)\\s+from\\s+(.+?)\\s+to\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ),
        Regex(
            "^${SUBJECT_PREFIX}about\\s+to\\s+(?:go|head|drive|walk|run|ride)\\s+from\\s+(.+?)\\s+to\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ),
        Regex(
            "^(?:please\\s+)?(?:play|put\\s+on|start|queue(?:\\s+up)?)\\s+(?:(?:my|the)\\s+)?(?:(?:music|playlist|songs|drive|ride|trail)\\s+)?(?:for\\s+(?:the\\s+)?(?:drive|ride|walk|trip|way)\\s+)?from\\s+(.+?)\\s+to\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ),
        Regex(
            "^from\\s+(.+?)\\s+to\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
    )

    private val destinationPatterns = listOf(
        Regex("^${SUBJECT_PREFIX}on\\s+(?:my|our)\\s+way\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE),
        Regex(
            "^${SUBJECT_PREFIX}(?:heading|headed|going|driving|walking|running|biking|cycling|riding|commuting|travelling|traveling|off)\\s+(?:over\\s+)?to\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ),
        Regex(
            "^(?:(?:(?:i(?:'m|\\s+am)|im|we(?:'re|\\s+are)|were)\\s+)(?:going\\s+)|${SUBJECT_PREFIX}(?:on\\s+(?:my|our)\\s+way|heading|headed|driving|walking|running|biking|cycling|riding|commuting|travelling|traveling)\\s+)(home)(?:\\s+(?:right\\s+now|now|soon|today|tonight|please))?$",
            RegexOption.IGNORE_CASE
        ),
        Regex("^${SUBJECT_PREFIX}(?:leaving|heading\\s+out)\\s+for\\s+(.+)$", RegexOption.IGNORE_CASE),
        Regex("^${SUBJECT_PREFIX}about\\s+to\\s+(?:go|head|drive|walk|run)\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE),
        Regex(
            "^(?:please\\s+)?(?:play|put\\s+on|start|queue(?:\\s+up)?)\\s+(?:my|the)\\s+playlist\\s+for\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ),
        Regex(
            "^(?:please\\s+)?(?:play|put\\s+on|start|queue(?:\\s+up)?)\\s+(?:my|the)\\s+(.+?)\\s+playlist$",
            RegexOption.IGNORE_CASE
        )
    )

    private val trailingDestinationNoise = Regex(
        "\\s+(?:right\\s+now|now|soon|today|tonight|please|playlist|music|songs)\\s*$",
        RegexOption.IGNORE_CASE
    )

    private val leadingPlaceArticle = Regex("^(?:the|my|a|an)\\s+", RegexOption.IGNORE_CASE)

    private val communityPlaylistPhrase = Regex(
        "\\b(?:(?:a|an|the|some)\\s+)?community\\s+playlists?\\b",
        RegexOption.IGNORE_CASE
    )
    private val leadingTopicConnector = Regex(
        "^(?:for|about|of|called|named|with|like|the|a|an|some)\\s+",
        RegexOption.IGNORE_CASE
    )
    private val trailingTopicNoise = Regex(
        "\\s+(?:please|right\\s+now|now)\\s*$",
        RegexOption.IGNORE_CASE
    )

    /**
     * Extracts the search topic when the listener asks for a community playlist (for example,
     * "play a chill lofi community playlist" or "find a community playlist for studying"), or
     * null when the sentence is an ordinary song, mood, or destination request.
     */
    fun communityPlaylist(spoken: String): String? {
        val said = normalise(spoken)
        if (said.isEmpty()) return null
        var body = wakePrefix.replace(said, "").trim()
        if (body.isEmpty() || !communityPlaylistPhrase.containsMatchIn(body)) return null
        val provider = onProviderSuffix.find(body)?.let { match ->
            body = body.removeRange(match.range).trim()
            providerHints.firstOrNull { it.first == match.groupValues[1].lowercase() }?.second
        }
        // Community playlists come from YouTube Music's public catalogue, never a Jellyfin server.
        if (provider == MusicProvider.JELLYFIN) return null
        var topic = stripLeadIns(body)
        topic = communityPlaylistPhrase.replace(topic, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim(':', '-', '"', '\'', ' ')
        var changed = true
        while (changed) {
            val next = trailingTopicNoise.replace(
                leadingTopicConnector.replace(topic, "").trim(),
                ""
            ).trim().trim(':', '-', '"', '\'', ' ')
            changed = next != topic
            topic = next
        }
        return topic.takeIf { it.isNotBlank() }
    }

    private fun cleanPlacePhrase(raw: String): String {
        var cleaned = raw.trim()
        var changed = true
        while (changed) {
            val next = trailingDestinationNoise.replace(cleaned, "").trim()
            changed = next != cleaned
            cleaned = next
        }
        return leadingPlaceArticle.replace(cleaned, "").trim()
    }

    /**
     * Extracts a two-place route when the listener says they are traveling between two pins
     * (e.g. "I'm going from Home to Work", "driving from Gym to Church", "from Home to Work"),
     * or null when the sentence is not a from→to route request.
     */
    fun route(spoken: String): RouteRequest? {
        val said = normalise(spoken)
        if (said.isEmpty()) return null
        val body = wakePrefix.replace(said, "").trim()
        if (body.isEmpty()) return null
        if (findMusicLead.containsMatchIn(body)) return null
        if (bySplit.containsMatchIn(body)) return null

        for (pattern in routePatterns) {
            val match = pattern.find(body) ?: continue
            val from = cleanPlacePhrase(match.groupValues[1])
            val to = cleanPlacePhrase(match.groupValues[2])
            if (from.isNotBlank() && to.isNotBlank() && !from.equals(to, ignoreCase = true)) {
                return RouteRequest(from = from, to = to)
            }
        }
        return null
    }

    /**
     * Extracts the destination when the listener says they are heading to a place (e.g.
     * "I'm on my way to the gym", "heading to work", "play my playlist for the beach"),
     * or null when the sentence is a normal song or mood request.
     */
    fun destination(spoken: String): String? {
        val said = normalise(spoken)
        if (said.isEmpty()) return null
        val body = wakePrefix.replace(said, "").trim()
        if (body.isEmpty()) return null
        if (findMusicLead.containsMatchIn(body)) return null
        // "Play On My Way by Alan Walker" is a track request, not a destination.
        if (bySplit.containsMatchIn(body)) return null

        var rawPlace: String? = null
        for (pattern in destinationPatterns) {
            val match = pattern.find(body)
            if (match != null) {
                rawPlace = match.groupValues[1].trim()
                break
            }
        }
        val cleaned = cleanPlacePhrase(rawPlace ?: return null)
        return cleaned.takeIf { it.isNotBlank() }
    }

    private val genericPlayMusicPattern = Regex(
        "^(?:please\\s+)?(?:(?:can|could|would)\\s+you\\s+)?(?:(?:play|put\\s+on|throw\\s+on|start(?:\\s+playing)?|queue(?:\\s+up)?|give\\s+me|find\\s+me|find)\\s+)?(?:me\\s+|us\\s+)?(?:some\\s+|any\\s+|a\\s+|my\\s+)?(?:music|songs?|tracks?|tunes?|something(?:\\s+good|\\s+to\\s+listen\\s+to|\\s+i\\s+like)?|stuff\\s+i\\s+like|my\\s+taste|taste\\s+quiz)(?:\\s+please|\\s+now|\\s+for\\s+me)?$",
        RegexOption.IGNORE_CASE
    )

    /**
     * True when the listener asked generically to play music (e.g. "play music", "play some music",
     * "play something", "put on a song", "play my taste") so Ask should pull directly from their
     * saved Taste Quiz answers.
     */
    fun isGenericPlayMusic(spoken: String): Boolean {
        val said = normalise(spoken)
        if (said.isEmpty()) return false
        val body = wakePrefix.replace(said, "").trim()
        if (body.isEmpty()) return false
        if (bySplit.containsMatchIn(body)) return false
        return genericPlayMusicPattern.matches(body)
    }

    /** Null when there is no song in what was said — silence, or a bare "play". */
    fun parse(spoken: String): AssistantRequest? {
        val said = normalise(spoken)
        if (said.isEmpty()) return null

        // "on Jellyfin" only says where to look; the song is what is left.
        var body = said
        val provider = onProviderSuffix.find(body)?.let { match ->
            body = body.removeRange(match.range).trim()
            providerHints.firstOrNull { it.first == match.groupValues[1].lowercase() }?.second
        }

        val asked = stripLeadIns(body)
        // Nothing but a command was said: "play", "please play", "hey soundtrail". There is no
        // request in it, and searching for the command word would answer with nonsense.
        if (asked.isEmpty() || leadIns.any { it.trim().equals(asked, ignoreCase = true) }) return null

        if (looksLikeAFeeling(said) && provider == null) {
            // The whole sentence goes to the mood engine: it reads "i feel" better than a
            // query would.
            return AssistantRequest(query = said, mood = true)
        }

        val named = nameSong(asked)
        // "the song X" said without an artist leaves the label on the query, so it comes off
        // here too — the title survives even when it is one word, because "the" is what says
        // the word after it is a title rather than part of the command.
        return AssistantRequest(
            query = named?.second ?: asked.stripSongWords().ifBlank { asked },
            title = named?.second,
            artist = named?.first,
            provider = provider,
            spoken = body
        )
    }

    /**
     * Turns dictation into plain words: curly quotes straightened, commas and full stops that a
     * recogniser inserts as pauses removed, runs of space collapsed.
     */
    /**
     * The feeling inside a "find music on Jellyfin that fits …" request, or null when the
     * sentence is something else entirely.
     *
     * Only a sentence that is actually about a feeling is claimed: there has to be a joining
     * phrase ("that fits"), a named service, or a mood cue. "Find music by the xx" is a song
     * request, and is left for the ordinary parser to read as one.
     */
    fun findMusic(spoken: String): MoodFindRequest? {
        val said = normalise(spoken)
        val lead = findMusicLead.find(said) ?: return null
        var rest = said.substring(lead.range.last + 1).trim()
        var provider: MusicProvider? = null
        findMusicProvider.find(rest)?.let { hit ->
            provider = providerHints.firstOrNull { it.first == hit.groupValues[1].lowercase() }?.second
            rest = rest.removeRange(hit.range).trim()
        }
        val joiner = findMusicFits.find(rest) ?: findMusicFor.find(rest)
        if (joiner != null) rest = rest.removeRange(joiner.range).trim()
        if (joiner == null && provider == null && !looksLikeAFeeling(said)) return null
        val text = rest.trim(':').trim().trim('"').trim()
        return text.takeIf { it.isNotBlank() }?.let { MoodFindRequest(it, provider) }
    }

    private fun normalise(spoken: String): String = spoken
        .replace('\u2018', '\'').replace('\u2019', '\'').replace('\u201B', '\'')
        .replace('\u201C', '"').replace('\u201D', '"')
        .replace(',', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()
        .trim('.', '!', '?', ';', ':', '"', '\'', '-', ' ')

    /**
     * Removes command words from the front, repeatedly, so "hey soundtrail, can you play" ends up
     * as the song. A bare verb is only removed when two or more words follow it, which is what
     * keeps "play Sunsets" from turning into a search for nothing.
     */
    private fun stripLeadIns(text: String): String {
        var current = text
        var changed = true
        while (changed) {
            changed = false
            for (lead in leadIns) {
                if (!current.startsWith(lead, ignoreCase = true)) continue
                val rest = current.removeRange(0, lead.length).trimStart()
                // Nothing but the command was said: there is no request in it.
                if (rest.isEmpty()) return ""
                if (lead.trim().split(' ').size == 1) {
                    // A single command word comes off only when a title of at least two words
                    // follows it — "Play Sunsets" keeps its words, because the song may well be
                    // called "Play" — and never when what follows starts with a command word of
                    // its own, which is how "Play Search and Destroy" and "Play Start Me Up"
                    // survive being read as two commands in a row.
                    if (rest.split(' ').size < 2) break
                    if (leadIns.any { rest.startsWith(it, ignoreCase = true) }) break
                }
                current = rest
                changed = true
                break
            }
        }
        return current.trim()
    }

    /** True when what was said is a feeling. A named artist makes it a song request instead. */
    private fun looksLikeAFeeling(said: String): Boolean {
        val lower = said.lowercase()
        if (bySplit.containsMatchIn(said)) return false
        return moodCues.any { lower.contains(it) }
    }

    /**
     * Splits "Sunsets by the XX" into artist and title. Null when the listener named no artist,
     * which keeps the whole phrase as the query — the common case for titles nobody would guess.
     */
    private fun nameSong(asked: String): Pair<String, String>? {
        val match = bySplit.find(asked) ?: return null
        val title = asked.substring(0, match.range.first).trim().stripSongWords()
        val artist = asked.substring(match.range.last + 1).trim()
        if (title.isEmpty() || artist.isEmpty()) return null
        return artist to title
    }

    /** Drops a "song" or "track" said before a title, without eating one that is the title. */
    private fun String.stripSongWords(): String {
        var value = this
        var changed = true
        while (changed) {
            changed = false
            val words = listOf(songWords, bareSongWords)
            for (group in words) {
                for (word in group) {
                    if (!value.startsWith(word, ignoreCase = true)) continue
                    val rest = value.removeRange(0, word.length).trimStart()
                    if (rest.isEmpty()) break
                    if (group === bareSongWords && rest.split(' ').size < 2) break
                    value = rest
                    changed = true
                    break
                }
                if (changed) break
            }
        }
        return value.trim()
    }
}
