package mob5824.soundtrail.app.taste

import java.text.Normalizer


/**
 * The taste profile, in the mood engine's own vocabulary.
 *
 * Deliberately not a mood profile: a mood is how you feel *now* and is a fixed point in
 * feature space, while taste is a set of leanings that only tilt the score. Keeping them
 * separate is what stops a quiz answer from silently overriding "I feel sad tonight".
 */
internal data class TasteProfile(
    /** Mood tags the listener's genres map onto, most-supported first. */
    val tags: List<String>,
    /** −1..1, where positive means "happy" material suits them. Null when no answer said. */
    val valenceBias: Double?,
    /** −1..1, positive meaning louder and faster. Null when no answer said. */
    val energyBias: Double?,
    /** Explicit genre ids, for showing back what was understood. */
    val genreIds: List<String>,
    /** Artist names as typed. */
    val artists: List<String>,
    /** True when the listener said they want unfamiliar music. */
    val likesDiscovery: Boolean
) {
    val isEmpty: Boolean get() = tags.isEmpty() && valenceBias == null && energyBias == null

    /**
     * How strongly taste is allowed to move a score. Small on purpose: the quiz is a hint,
     * and a four-question quiz that outvoted the actual mix would be a worse app.
     */
    val strength: Double get() = 0.12
}

/**
 * What the listener picked, by question id. A missing or empty set is a skip.
 *
 * Stored as ids only — never the labels, never free text — so the same answer survives a
 * reworded question and reads as the same thing on the next upgrade.
 */
internal data class TasteAnswers(
    val picked: Map<String, Set<String>> = emptyMap(),
    /** Names the listener typed; trimmed and capped by [TasteQuiz.profile]. */
    val artists: List<String> = emptyList()
) {
    fun ids(questionId: String): Set<String> = picked[questionId].orEmpty()

    /** True when nothing at all was answered, so the quiz produced no profile. */
    val isEmpty: Boolean get() = picked.values.all { it.isEmpty() } && artists.isEmpty()

    /** Answers one question, respecting its limit. An empty set clears it (a skip). */
    fun with(questionId: String, ids: Set<String>): TasteAnswers {
        val question = TasteQuiz.questions.firstOrNull { it.id == questionId } ?: return this
        val kept = ids.take(question.limit).toSet()
        return copy(picked = picked + (questionId to kept))
    }
}

/**
 * The entry quiz: a short, answerable-while-bored set of questions whose only purpose is to make
 * the first mood mix not-terrible.
 *
 * Everything here is plain Kotlin — no Android, no network, no storage — so the scoring can be
 * tested on the JVM and the same answers produce the same profile on every device. Two rules hold
 * across the whole file:
 *
 * - **An answer never leaves the phone.** The quiz writes to the same private preferences file the
 *   mood settings already use, which is excluded from every backup, never synced, and never put in
 *   an export. There is no server to send it to and no code to do it.
 * - **Every question is skippable.** Skipping means "no opinion", which contributes nothing at
 *   all — never a default, never a guess. An empty quiz produces an empty profile and changes no
 *   behaviour.
 *
 * The vocabulary is the mood engine's own. A genre answer is not stored as a free-text string and
 * hoping something later understands it; it maps onto the very tags the mood catalogue and
 * `TrackMoodTags` already use, so an answer can actually change a mix score.
 */
internal object TasteQuiz {

    // ----- the questions -----

    /**
     * One genre option. [tags] are mood-engine tag ids, exactly as the scorer spells them.
     *
     * Several options deliberately share tags: "Rock" and "Metal" both want loud guitars, and a
     * listener who picks both should not have their taste counted twice as strongly as one who
     * picks one. [feature] carries what the tag vocabulary cannot express — that metal is darker
     * than rock, say — so two options can share a tag and still not be identical.
     */
    internal data class GenreOption(
        val id: String,
        val label: String,
        val tags: List<String>,
        /** (energy, valence) pull for this genre, 0..1 each; null to let the tags speak. */
        val feature: Pair<Double, Double>? = null
    )

    /** An artist the listener names themselves. */
    internal data class ArtistOption(val id: String, val label: String)

    /**
     * One question. [limit] is how many choices may be picked; [options] is what can be picked.
     *
     * A question with a [limit] of 1 or more and an empty selection is a skip, and is always valid.
     */
    internal data class Question(
        val id: String,
        val prompt: String,
        val hint: String,
        val options: List<GenreOption>,
        val limit: Int,
        val multiple: Boolean = true
    )

    /** The genres, in the order they are shown. Tags must exist in the mood vocabulary. */
    val genres: List<GenreOption> = listOf(
        GenreOption("pop", "Pop", listOf("pop"), 0.68 to 0.86),
        GenreOption("bedroom-pop", "Bedroom pop", listOf("pop", "lofi", "chill"), 0.36 to 0.62),
        GenreOption("pop-rock", "Pop rock", listOf("pop", "rock"), 0.74 to 0.76),
        GenreOption("hiphop", "Hip-hop", listOf("hiphop"), 0.72 to 0.70),
        GenreOption("trap", "Trap / drill", listOf("hiphop"), 0.84 to 0.52),
        GenreOption("rnb", "R&B / soul", listOf("rnb", "soul"), 0.50 to 0.74),
        GenreOption("neosoul", "Neo-soul", listOf("rnb", "soul"), 0.42 to 0.70),
        GenreOption("rock", "Rock", listOf("rock"), 0.72 to 0.60),
        GenreOption("alt-rock", "Alt rock", listOf("rock"), 0.68 to 0.52),
        GenreOption("classic-rock", "Classic rock", listOf("rock"), 0.70 to 0.66),
        GenreOption("indie", "Indie / alternative", listOf("rock"), 0.56 to 0.58),
        GenreOption("grunge", "Grunge / emo", listOf("rock", "punk"), 0.76 to 0.34),
        GenreOption("midwest-emo", "Midwest emo", listOf("rock", "punk"), 0.58 to 0.34),
        GenreOption("slowcore", "Slowcore", listOf("rock", "chill"), 0.22 to 0.30),
        GenreOption("metal", "Metal", listOf("metal"), 0.92 to 0.32),
        GenreOption("punk", "Punk", listOf("punk"), 0.86 to 0.48),
        GenreOption("ska", "Ska / pop-punk", listOf("punk", "rock"), 0.84 to 0.72),
        GenreOption("edm", "Electronic / EDM", listOf("edm"), 0.90 to 0.76),
        GenreOption("house", "House / techno", listOf("edm", "dance"), 0.88 to 0.76),
        GenreOption("dnb", "Drum & bass", listOf("edm"), 0.94 to 0.70),
        GenreOption("dubstep", "Dubstep / bass", listOf("edm"), 0.92 to 0.58),
        GenreOption("trance", "Trance / synthwave", listOf("edm", "ambient"), 0.76 to 0.72),
        GenreOption("dance", "Dance / Latin", listOf("dance"), 0.85 to 0.86),
        GenreOption("latin", "Latin / reggaeton", listOf("dance"), 0.84 to 0.88),
        GenreOption("afrobeats", "Afrobeats / amapiano", listOf("dance"), 0.78 to 0.84),
        GenreOption("funk", "Funk / disco", listOf("soul", "dance"), 0.80 to 0.88),
        GenreOption("jazz", "Jazz / blues", listOf("jazz"), 0.42 to 0.65),
        GenreOption("blues", "Blues", listOf("jazz"), 0.44 to 0.45),
        GenreOption("bossanova", "Bossa nova", listOf("jazz", "chill"), 0.32 to 0.74),
        GenreOption("classical", "Classical", listOf("classical"), 0.30 to 0.55),
        GenreOption("acoustic", "Acoustic / folk", listOf("acoustic", "country"), 0.35 to 0.60),
        GenreOption("folk", "Folk / americana", listOf("country", "acoustic"), 0.36 to 0.58),
        GenreOption("folk-pop", "Folk pop", listOf("acoustic", "pop"), 0.44 to 0.68),
        GenreOption("lofi", "Lo-fi / chill", listOf("lofi", "chill"), 0.26 to 0.62),
        GenreOption("ambient", "Ambient", listOf("ambient"), 0.14 to 0.55),
        GenreOption("country", "Country", listOf("country"), 0.45 to 0.60),
        GenreOption("reggae", "Reggae", listOf("reggae"), 0.50 to 0.75),
        GenreOption("dancehall", "Dancehall / dub", listOf("reggae", "dance"), 0.74 to 0.80),
        GenreOption("christian", "Christian / worship", listOf("soul", "acoustic"), 0.56 to 0.86),
        GenreOption("gospel", "Gospel / choir", listOf("soul"), 0.62 to 0.86),
        GenreOption("kpop", "K-pop", listOf("anime", "pop"), 0.80 to 0.84),
        GenreOption("anime", "Anime / J-pop", listOf("anime"), 0.60 to 0.70),
        GenreOption("soundtrack", "Video game / OST", listOf("anime", "epic"), 0.66 to 0.68),
        GenreOption("epic", "Cinematic / scores", listOf("epic"), 0.78 to 0.70)
    )

    /** Short lists so the quiz stays a quiz; the listener can name their own too. */
    val suggestedArtists: List<ArtistOption> = listOf(
        ArtistOption("any", "Anything, really"),
        ArtistOption("pop", "Pop names"),
        ArtistOption("hiphop", "Rap names"),
        ArtistOption("rock", "Rock & metal"),
        ArtistOption("electronic", "Electronic")
    )

    /**
     * Local on-device artist catalog for the onboarding autocomplete dropdown.
     *
     * Kept entirely on-device so typing an artist name during onboarding never sends a keystroke
     * over the network; callers may also pass artists already in the listener's local library.
     */
    val artistCatalog: List<String> = listOf(
        // Pop
        "Adele", "Ariana Grande", "Billie Eilish", "Bruno Mars", "Carly Rae Jepsen",
        "Chappell Roan", "Charli xcx", "Coldplay", "Doja Cat", "Dua Lipa",
        "Ed Sheeran", "Harry Styles", "Katy Perry", "Lady Gaga", "Lana Del Rey",
        "Lorde", "Madonna", "Michael Jackson", "Miley Cyrus", "Olivia Rodrigo",
        "Prince", "Rihanna", "Robyn", "Sabrina Carpenter", "Sia",
        "Taylor Swift", "The Weeknd", "Troye Sivan",
        // Hip-hop / Trap / Rap
        "21 Savage", "2Pac", "A\$AP Rocky", "Central Cee", "Childish Gambino",
        "Denzel Curry", "Drake", "Eminem", "Future", "J. Cole",
        "JAY-Z", "JID", "Kanye West", "Kendrick Lamar", "Kid Cudi",
        "Lauryn Hill", "Lil Wayne", "Little Simz", "Mac Miller", "Megan Thee Stallion",
        "MF DOOM", "Nas", "Nicki Minaj", "OutKast", "Playboi Carti",
        "Pop Smoke", "Run The Jewels", "Skepta", "Stormzy", "Travis Scott",
        "Tyler, The Creator", "Wu-Tang Clan",
        // R&B / Soul / Neo-soul / Funk / Gospel
        "Alicia Keys", "Amy Winehouse", "Anderson .Paak", "Aretha Franklin", "Beyoncé",
        "Daniel Caesar", "D'Angelo", "Earth, Wind & Fire", "Erykah Badu", "Frank Ocean",
        "H.E.R.", "James Brown", "Janelle Monáe", "Kali Uchis", "Kaytranada",
        "Khruangbin", "Kirk Franklin", "Marvin Gaye", "Maverick City Music", "Miguel",
        "Nile Rodgers & Chic", "Otis Redding", "Parcels", "Sampha", "Solange",
        "Stevie Wonder", "Summer Walker", "SZA", "Thundercat", "Usher",
        "Victoria Monét", "Vulfpeck",
        // Rock / Indie / Alternative / Grunge / Punk / Ska
        "AC/DC", "Arctic Monkeys", "blink-182", "Blur", "David Bowie",
        "Fall Out Boy", "Fleetwood Mac", "Foo Fighters", "Gorillaz", "Green Day",
        "Guns N' Roses", "Japanese Breakfast", "Jimmy Eat World", "Joy Division", "Led Zeppelin",
        "Linkin Park", "Mac DeMarco", "Mitski", "My Chemical Romance", "Nirvana",
        "No Doubt", "Oasis", "Paramore", "Pearl Jam", "Phoebe Bridgers",
        "Pink Floyd", "Pixies", "Queen", "Radiohead", "Red Hot Chili Peppers",
        "Soundgarden", "Sublime", "Tame Impala", "The 1975", "The Beatles",
        "The Clash", "The Cure", "The Killers", "The Rolling Stones", "The Smiths",
        "The Strokes", "Vampire Weekend", "Weezer",
        // Metal
        "Avenged Sevenfold", "Black Sabbath", "Bring Me The Horizon", "Deftones", "Gojira",
        "Iron Maiden", "Judas Priest", "Korn", "Mastodon", "Megadeth",
        "Metallica", "Nightwish", "Opeth", "Pantera", "Rammstein",
        "Slayer", "Slipknot", "Spiritbox", "System of a Down", "Tool",
        // Electronic / EDM / House / Techno / DnB / Dubstep / Synthwave / Lo-fi / Ambient
        "Above & Beyond", "Aphex Twin", "Armin van Buuren", "Avicii", "Bicep",
        "Boards of Canada", "Bonobo", "Brian Eno", "Burial", "Calvin Harris",
        "Caribou", "Chase & Status", "Daft Punk", "deadmau5", "Disclosure",
        "Flume", "Four Tet", "Fred again..", "Jamie xx", "Justice",
        "Kavinsky", "LCD Soundsystem", "M83", "Massive Attack",
        "Nujabes", "ODESZA", "Pendulum", "Peggy Gou", "Porter Robinson",
        "RÜFÜS DU SOL", "Sigur Rós", "Skrillex", "Sub Focus", "The Chemical Brothers",
        "The Midnight", "The Prodigy", "Tiësto", "Tycho",
        // Latin / Afrobeats / Reggae / Dancehall / Bossa nova
        "Antônio Carlos Jobim", "Astrud Gilberto", "Bad Bunny", "Bob Marley & The Wailers",
        "Burna Boy", "Daddy Yankee", "Feid", "J Balvin", "João Gilberto",
        "Karol G", "Peso Pluma", "Rema", "Rosalía", "Sean Paul",
        "Shakira", "Stan Getz", "Tems", "Tyla", "Vybz Kartel",
        "Wizkid",
        // Jazz / Blues
        "B.B. King", "Bill Evans", "Chet Baker", "Ella Fitzgerald",
        "Etta James", "Herbie Hancock", "John Coltrane", "Kamasi Washington", "Laufey",
        "Louis Armstrong", "Miles Davis", "Muddy Waters", "Nina Simone", "Robert Glasper",
        "Stevie Ray Vaughan", "Thelonious Monk",
        // Classical / Cinematic / Video game OST
        "Claude Debussy", "Frédéric Chopin", "Hans Zimmer", "Hildur Guðnadóttir", "Joe Hisaishi",
        "Johann Sebastian Bach", "John Williams", "Koji Kondo", "Lena Raine", "Ludwig van Beethoven",
        "Ludovico Einaudi", "Max Richter", "Nobuo Uematsu", "Olafur Arnalds", "Ramin Djawadi",
        "Toby Fox", "Wolfgang Amadeus Mozart", "Yoko Shimomura",
        // Country / Acoustic / Folk
        "Bon Iver", "Chris Stapleton", "Dolly Parton", "Fleet Foxes", "Hozier",
        "Iron & Wine", "Johnny Cash", "Joni Mitchell", "Kacey Musgraves", "Luke Combs",
        "Morgan Wallen", "Nick Drake", "Noah Kahan", "Simon & Garfunkel", "Sufjan Stevens",
        "Tyler Childers", "Willie Nelson", "Zach Bryan",
        // K-pop / Anime / J-pop
        "Ado", "ATEEZ", "BABYMETAL", "BLACKPINK", "BTS",
        "EVE", "Fujii Kaze", "IVE", "Kenshi Yonezu", "LE SSERAFIM",
        "LiSA", "NewJeans", "Official HIGE DANdism", "RADWIMPS", "SEVENTEEN",
        "Stray Kids", "TWICE", "Utada Hikaru", "YOASOBI", "Yorushika",
        // Classic rock
        "AC/DC", "Boston", "Creedence Clearwater Revival", "Eagles", "Fleetwood Mac",
        "Journey", "Led Zeppelin", "Lynyrd Skynyrd", "Pink Floyd", "Queen",
        "The Beatles", "The Rolling Stones", "Tom Petty",
        // Christian / Worship
        "Brandon Lake", "Casting Crowns", "Chris Tomlin", "Elevation Worship",
        "for KING & COUNTRY", "Hillsong Worship", "Lauren Daigle", "Maverick City Music",
        "MercyMe", "Phil Wickham",
        // Bedroom pop / Pop rock / Midwest emo / Folk pop / Slowcore
        "American Football", "Beabadoobee", "Cap'n Jazz", "Cigarettes After Sex", "Clairo",
        "Cuco", "Duster", "Free Throw", "Galaxie 500", "Girl in Red",
        "Gracie Abrams", "Hot Mulligan", "Imagine Dragons", "Lizzy McAlpine", "Low",
        "Marietta", "Maroon 5", "Mazzy Star", "Men I Trust", "Modern Baseball",
        "Mom Jeans.", "Mumford & Sons", "Of Monsters and Men", "OneRepublic", "Panic! At The Disco",
        "Red House Painters", "Rex Orange County", "Sign Crushes Motorist", "Still Woozy",
        "The Front Bottoms", "The Lumineers", "Twenty One Pilots", "Vance Joy",
        // Art pop / Experimental
        "Björk", "FKA twigs", "Kate Bush", "Portishead"
    ).distinctBy { it.lowercase() }

    /**
     * The questions, in order.
     *
     * Kept short on purpose: four answers, every one optional. A quiz that takes a minute to skip
     * is not an entry quiz, it is a barrier.
     */
    val questions: List<Question> = listOf(
        Question(
            id = "genres",
            prompt = "What do you reach for first?",
            hint = "Pick up to ten. This is the one that shapes your recommendations most.",
            options = genres,
            limit = 10
        ),
        Question(
            id = "discovery",
            prompt = "How do you like to find new music?",
            hint = "We'll lean your mixes either way.",
            options = listOf(
                GenreOption("discover-new", "Somewhere new every time", emptyList()),
                GenreOption("discover-known", "What I already love", emptyList())
            ),
            limit = 1,
            multiple = false
        ),
        Question(
            id = "energy",
            prompt = "What's the usual speed of your day?",
            hint = "Calmer days lean toward slower mixes.",
            options = listOf(
                GenreOption("energy-calm", "Slow and still", emptyList(), 0.22 to 0.55),
                GenreOption("energy-mixed", "Up and down", emptyList(), 0.55 to 0.70),
                GenreOption("energy-high", "Fast and loud", emptyList(), 0.88 to 0.78)
            ),
            limit = 1,
            multiple = false
        ),
        Question(
            id = "time",
            prompt = "When do you listen most?",
            hint = "We check the clock, but your answer wins.",
            options = listOf(
                GenreOption("time-morning", "Early mornings", emptyList()),
                GenreOption("time-day", "Through the day", emptyList()),
                GenreOption("time-evening", "Evenings", emptyList()),
                GenreOption("time-night", "Late at night", emptyList())
            ),
            limit = 1,
            multiple = false
        )
    )

    // ----- answers, and what they mean -----

    /**
     * What the listener picked, by question id. A missing or empty set is a skip.
     *
     * Stored as ids only — never the labels, never free text — so the same answer survives a
     * reworded question and reads as the same thing on the next upgrade.
     */

    /** Nobody needs more than a few names, and a long list would only bloat the profile. */
    const val MAX_ARTISTS = 5

    /** Longest artist name kept; the listener types these. */
    const val MAX_ARTIST_LENGTH = 60

    /**
     * Cleans a hand-typed artist name: trimmed, collapsed whitespace, capped.
     *
     * A blank name is dropped rather than stored, because an empty row in a profile is noise that
     * later looks like a preference the listener never expressed.
     */
    /**
     * Auto-uppercases the first letter of each word while preserving spaces as the listener types
     * an artist name (e.g. "led zeppelin" -> "Led Zeppelin", "chris " -> "Chris ").
     */
    fun capitalizeWords(raw: String): String {
        if (raw.isEmpty()) return raw
        val out = StringBuilder(raw.length)
        var startOfWord = true
        for (ch in raw) {
            if (ch.isWhitespace() || ch == '-' || ch == '/') {
                out.append(ch)
                startOfWord = true
            } else if (startOfWord) {
                out.append(ch.uppercaseChar())
                startOfWord = false
            } else {
                out.append(ch)
            }
        }
        return out.toString()
    }

    /**
     * Builds search queries directly from the listener's saved Taste Quiz answers (favorite
     * artists, picked genres, and energy preference) for generic "play music" requests.
     */
    fun buildTastePlayQueries(answers: TasteAnswers, profile: TasteProfile?): List<String> {
        val queries = LinkedHashSet<String>()
        answers.artists.mapNotNull(::cleanArtist).forEach { queries.add(it) }
        val genreById = genres.associateBy { it.id }
        answers.ids("genres").forEach { id ->
            val label = genreById[id]?.label ?: return@forEach
            // Use the primary genre phrase cleanly (e.g. "Christian / worship" -> "Christian worship music").
            val clean = label.replace("/", " ").replace(Regex("\\s+"), " ").trim()
            queries.add("$clean music")
        }
        if (queries.isEmpty() && profile != null) {
            profile.artists.mapNotNull(::cleanArtist).forEach { queries.add(it) }
            profile.tags.take(3).forEach { tag -> queries.add("$tag music") }
            if (queries.isEmpty()) {
                when {
                    (profile.energyBias ?: 0.0) <= -0.25 -> queries.add("chill relaxing music")
                    (profile.energyBias ?: 0.0) >= 0.25 -> queries.add("upbeat energetic hits")
                }
            }
        }
        return queries.toList()
    }

    fun cleanArtist(raw: String): String? = capitalizeWords(
        raw.trim().replace(Regex("\\s+"), " ").take(MAX_ARTIST_LENGTH)
    ).takeIf { it.isNotBlank() }

    /**
     * Matching artist suggestions for the onboarding dropdown as the listener types.
     *
     * Runs entirely on-device over [extraArtists] (such as artists already in the listener's
     * local pins and playlists) plus [artistCatalog]. Prefix matches rank first, then word-start
     * matches, then substring matches; accents and case are ignored so "bjork" finds "Björk".
     */
    fun suggestArtists(
        query: String,
        alreadyPicked: List<String> = emptyList(),
        extraArtists: List<String> = emptyList(),
        limit: Int = 6
    ): List<String> {
        val needle = foldArtist(query)
        if (needle.isEmpty() || limit <= 0) return emptyList()
        val pickedFolded = HashSet<String>(alreadyPicked.size)
        for (artist in alreadyPicked) {
            val folded = foldArtist(artist)
            if (folded.isNotEmpty()) pickedFolded.add(folded)
        }
        val seen = HashSet<String>()
        val prefix = ArrayList<String>()
        val wordStart = ArrayList<String>()
        val substring = ArrayList<String>()

        fun consider(raw: String) {
            val cleaned = cleanArtist(raw) ?: return
            val folded = foldArtist(cleaned)
            if (folded.isEmpty() || folded in pickedFolded || !seen.add(folded)) return
            when {
                folded.startsWith(needle) -> prefix.add(cleaned)
                folded.split(' ').any { word -> word.startsWith(needle) } -> wordStart.add(cleaned)
                folded.contains(needle) -> substring.add(cleaned)
            }
        }

        for (artist in extraArtists) consider(artist)
        for (artist in artistCatalog) consider(artist)

        val out = ArrayList<String>(limit)
        for (bucket in listOf(prefix, wordStart, substring)) {
            for (name in bucket) {
                if (out.size >= limit) return out
                out.add(name)
            }
        }
        return out
    }

    private fun foldArtist(raw: String): String {
        val stripped = runCatching {
            Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
        }.getOrElse { raw.lowercase() }
        return stripped
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
    }

    // ----- the profile the answers become -----

    /**
     * Turns answers into a profile.
     *
     * The biases are the *average of what was picked*, not a sum, so picking three genres does not
     * make someone three times as loud as picking one. When no answer carried a feature (genres
     * like "anything, really"), the bias is null rather than zero — zero would mean "exactly
     * mid-energy", which is a claim the listener never made.
     */
    fun profile(answers: TasteAnswers): TasteProfile {
        val chosenGenres = genres.filter { option ->
            answers.ids("genres").contains(option.id)
        }
        val tags = chosenGenres
            .flatMap { it.tags }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
            .distinct()

        // Every option that was picked across every question, so "fast and loud" contributes its
        // energy as surely as a loud genre does.
        val pickedOptions: List<GenreOption> = questions
            .flatMap { question ->
                question.options.filter { answers.ids(question.id).contains(it.id) }
            }

        val features = pickedOptions.mapNotNull { it.feature }
        val valenceBias = features.takeIf { it.isNotEmpty() }
            ?.map { it.second }
            ?.average()
        val energyBias = features.takeIf { it.isNotEmpty() }
            ?.map { it.first }
            ?.average()

        val artists = answers.artists
            .mapNotNull(::cleanArtist)
            .distinctBy { it.lowercase() }
            .take(MAX_ARTISTS)

        return TasteProfile(
            tags = tags,
            // Centred on 0.5, then doubled, so "mid" answers honestly read as no strong pull.
            valenceBias = valenceBias?.let { ((it - 0.5) * 2.0).coerceIn(-1.0, 1.0) },
            energyBias = energyBias?.let { ((it - 0.5) * 2.0).coerceIn(-1.0, 1.0) },
            genreIds = chosenGenres.map { it.id },
            artists = artists,
            likesDiscovery = answers.ids("discovery").contains("discover-new")
        )
    }

    /**
     * A sentence for the result card: what was understood, in the listener's terms.
     *
     * Says "nothing" plainly rather than dressing an empty quiz up as a preference.
     */
    fun summary(profile: TasteProfile): String {
        if (profile.isEmpty && profile.artists.isEmpty()) {
            return "Nothing answered, so your mixes are unchanged."
        }
        val parts = mutableListOf<String>()
        val labels = genres.filter { profile.genreIds.contains(it.id) }.map { it.label }
        if (labels.isNotEmpty()) parts += labels.joinToString(", ")
        val lean = when {
            profile.energyBias == null -> null
            profile.energyBias >= 0.25 -> "louder and faster"
            profile.energyBias <= -0.25 -> "calmer and slower"
            else -> null
        }
        if (lean != null) parts += lean
        if (profile.artists.isNotEmpty()) parts += "artists like ${profile.artists.joinToString(", ")}"
        if (profile.likesDiscovery) parts += "open to new music"
        return if (parts.isEmpty()) {
            "Saved, but nothing here narrows your mixes yet."
        } else {
            parts.joinToString(" · ")
        }
    }

    /**
     * The tags a taste profile adds to a mood profile's own tags.
     *
     * Kept as a separate function rather than folded into [profile] so the caller decides when a
     * hint applies — a quick "I feel sad" pick and a genre preference should not be blended the
     * same way, and that choice belongs where the mix is built.
     */
    fun tagsFor(profile: TasteProfile, limit: Int = 4): List<String> = profile.tags.take(limit)

    /**
     * A bias as a label, for the UI. Null when the profile has no opinion.
     */
    fun biasLabel(value: Double, low: String, high: String): String? = when {
        value >= 0.25 -> high
        value <= -0.25 -> low
        else -> null
    }
}
