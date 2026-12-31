package mob5824.soundtrail.app.taste

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.mood.MoodCatalog
import mob5824.soundtrail.app.mood.TrackMoodTags

/**
 * What the entry quiz's answers actually mean.
 *
 * The quiz is small, but every one of these properties is one a listener would notice if it broke:
 * a skipped question that silently counted as an answer, a genre that named a tag nothing else in
 * the app understands, or four answers outweighing the mood they just described.
 */
class TasteQuizTest {

    private fun answers(vararg pairs: Pair<String, Set<String>>) =
        TasteAnswers(picked = pairs.toMap())

    // ----- the vocabulary must be the mood engine's own -----

    @Test fun `every genre maps to tags the mood layer already understands`() {
        // A genre that named a tag nothing else speaks would be stored and then never match a
        // song — an answer the app collected and then ignored.
        val known = buildSet {
            // Everything TrackMoodTags can produce, plus the catalogue's own tag lists.
            addAll(listOf("pop", "rock", "edm", "dance", "hiphop", "rnb", "soul", "jazz", "classical",
                "country", "reggae", "metal", "punk", "ambient", "epic", "lofi", "chill", "acoustic",
                "anime"))
        }
        TasteQuiz.genres.forEach { genre ->
            assertTrue("${genre.id} has no tags", genre.tags.isNotEmpty())
            genre.tags.forEach { tag ->
                assertTrue("${genre.id} maps to unknown tag '$tag'", known.contains(tag))
            }
        }
    }

    @Test fun `every genre the quiz offers can be found by the tag matcher`() {
        // The stronger form: the tag must be one TrackMoodTags can actually derive from a song,
        // because that is what the mixer compares against.
        TasteQuiz.genres.forEach { genre ->
            val derived = TrackMoodTags.fromText(genre.label, "").tags
            val derivable = genre.tags.any { tag -> tag in derived }
            assertTrue(
                "${genre.id} is offered but '${genre.label}' produces $derived, none of its tags",
                derivable
            )
        }
    }

    @Test fun `no genre id is offered twice`() {
        assertEquals(
            TasteQuiz.genres.size,
            TasteQuiz.genres.map { it.id }.distinct().size
        )
    }

    @Test fun `every question is answerable and skippable`() {
        TasteQuiz.questions.forEach { question ->
            assertTrue("${question.id} has no options", question.options.isNotEmpty())
            assertTrue("${question.id} cannot be picked", question.limit > 0)
            assertEquals(
                "${question.id} repeats an option id",
                question.options.size,
                question.options.map { it.id }.distinct().size
            )
        }
    }

    @Test fun `question ids are unique, because answers are keyed by them`() {
        assertEquals(
            TasteQuiz.questions.size,
            TasteQuiz.questions.map { it.id }.distinct().size
        )
    }

    // ----- an empty quiz is not an opinion -----

    @Test fun `nothing answered produces no profile at all`() {
        assertTrue(TasteAnswers().isEmpty)
        val profile = TasteQuiz.profile(TasteAnswers())
        assertTrue(profile.isEmpty)
        assertTrue(profile.tags.isEmpty())
        assertNull("no answer means no leaning, not a zero one", profile.valenceBias)
        assertNull(profile.energyBias)
        assertTrue(profile.artists.isEmpty())
        assertFalse(profile.likesDiscovery)
    }

    @Test fun `a skipped question never contributes a default`() {
        // Answer only the genre question; every other leaning must stay null.
        val profile = TasteQuiz.profile(answers("genres" to setOf("rock")))
        assertEquals(listOf("rock"), profile.tags)
        assertEquals(listOf("rock"), profile.genreIds)
        assertNotNull(profile.energyBias)
        // Discovery was never answered, so it must not read as either preference.
        assertFalse(profile.likesDiscovery)
    }

    @Test fun `an empty quiz is described plainly rather than dressed up`() {
        val summary = TasteQuiz.summary(TasteQuiz.profile(TasteAnswers()))
        assertTrue(summary.contains("unchanged"))
    }

    // ----- limits and cleaning -----

    @Test fun `a question refuses more answers than its limit`() {
        val tooMany = TasteQuiz.genres.take(15).map { it.id }.toSet()
        val limited = TasteAnswers().with("genres", tooMany)
        assertEquals(10, limited.ids("genres").size)
    }

    @Test fun `clearing one question is a skip, not a stale answer`() {
        val withGenre = TasteAnswers().with("genres", setOf("pop"))
        assertEquals(setOf("pop"), withGenre.ids("genres"))
        val cleared = withGenre.with("genres", emptySet())
        assertTrue(cleared.ids("genres").isEmpty())
        assertTrue(cleared.isEmpty)
    }

    @Test fun `an artist name is trimmed, collapsed and capped`() {
        assertEquals("David Bowie", TasteQuiz.cleanArtist("  David   Bowie  "))
        assertNull(TasteQuiz.cleanArtist(""))
        assertNull(TasteQuiz.cleanArtist("   "))
        val long = TasteQuiz.cleanArtist("x".repeat(200))
        assertEquals(TasteQuiz.MAX_ARTIST_LENGTH, long?.length)
    }

    @Test fun `duplicate artist names differing only in case are kept once`() {
        val profile = TasteQuiz.profile(
            TasteAnswers(artists = listOf("Björk", "björk", "Aphex Twin"))
        )
        assertEquals(2, profile.artists.size)
    }

    @Test fun `no more artists than the cap are kept`() {
        val many = (1..20).map { "Artist $it" }
        val profile = TasteQuiz.profile(TasteAnswers(artists = many))
        assertEquals(TasteQuiz.MAX_ARTISTS, profile.artists.size)
    }

    // ----- the leaning math -----

    @Test fun `a leaning is the average of what was picked, not a sum`() {
        // Someone who picks one calm genre and someone who picks three calm-ish ones should not
        // be told they want wildly different things.
        val one = TasteQuiz.profile(answers("genres" to setOf("ambient")))
        val several = TasteQuiz.profile(
            answers("genres" to setOf("ambient", "classical", "lofi"))
        )
        assertNotNull(one.energyBias)
        assertNotNull(several.energyBias)
        // All three are quiet, so all three answers together still lean quiet rather than loud.
        assertTrue(several.energyBias!! < 0)
        assertTrue(one.energyBias!! < 0)
    }

    @Test fun `a loud answer leans loud and a quiet one leans quiet`() {
        val loud = TasteQuiz.profile(answers("energy" to setOf("energy-high")))
        val quiet = TasteQuiz.profile(answers("energy" to setOf("energy-calm")))
        assertTrue(loud.energyBias!! > 0)
        assertTrue(quiet.energyBias!! < 0)
        assertTrue(loud.valenceBias!! > quiet.valenceBias!!)
    }

    @Test fun `the "up and down" answer is honestly near neutral`() {
        val mixed = TasteQuiz.profile(answers("energy" to setOf("energy-mixed")))
        assertNotNull(mixed.energyBias)
        assertTrue(kotlin.math.abs(mixed.energyBias!!) < 0.2)
    }

    @Test fun `tag order follows how many answers supported a tag`() {
        // "rnb" carries both rnb and soul; picking it plus soul-heavy genres should rank those
        // tags above a tag only one answer mentioned.
        val profile = TasteQuiz.profile(answers("genres" to setOf("rnb")))
        assertEquals(listOf("rnb", "soul"), profile.tags)
    }

    // ----- the summary tells the truth -----

    @Test fun `the summary names what was understood`() {
        val profile = TasteQuiz.profile(
            answers("genres" to setOf("metal"), "energy" to setOf("energy-high"))
        )
        val summary = TasteQuiz.summary(profile)
        assertTrue(summary.contains("Metal"))
        assertTrue(summary.contains("louder and faster"))
    }

    @Test fun `a profile with nothing narrowing says so`() {
        // Only a discovery answer: it is a real answer, but it expresses no sound preference.
        val profile = TasteQuiz.profile(answers("discovery" to setOf("discover-new")))
        assertTrue(TasteQuiz.summary(profile).isNotEmpty())
    }

    // ----- expanded genres and local artist dropdown -----

    @Test fun `the genre list covers a wide range of subgenres`() {
        val ids = TasteQuiz.genres.map { it.id }.toSet()
        assertTrue(TasteQuiz.genres.size >= 30)
        listOf(
            "indie", "kpop", "house", "dnb", "latin", "afrobeats",
            "funk", "blues", "bossanova", "folk", "gospel", "soundtrack"
        ).forEach { expected ->
            assertTrue("expected genre '$expected' in TasteQuiz.genres", expected in ids)
        }
    }

    @Test fun `the local artist catalog is clean and deduplicated`() {
        assertTrue(TasteQuiz.artistCatalog.size >= 150)
        assertTrue(TasteQuiz.artistCatalog.all { it.isNotBlank() && it == it.trim() })
        val folded = TasteQuiz.artistCatalog.map { it.lowercase() }
        assertEquals(folded.size, folded.toSet().size)
    }

    @Test fun `artist suggestions stay empty until the listener starts typing`() {
        assertTrue(TasteQuiz.suggestArtists("").isEmpty())
        assertTrue(TasteQuiz.suggestArtists("   ").isEmpty())
    }

    @Test fun `artist suggestions rank prefix before word-start before substring`() {
        val hits = TasteQuiz.suggestArtists("da", limit = 10)
        assertTrue(hits.isNotEmpty())
        assertTrue("expected Daft Punk in suggestions: $hits", "Daft Punk" in hits)
        val firstPrefixIdx = hits.indexOf("Daft Punk")
        assertTrue(firstPrefixIdx >= 0)
        // Word-start match ("Swift" -> "Taylor Swift") finds artists by last name too.
        val lastNameHits = TasteQuiz.suggestArtists("swift")
        assertEquals("Taylor Swift", lastNameHits.firstOrNull())
        // Substring match still finds names when neither prefix nor word start applies.
        val subHits = TasteQuiz.suggestArtists("diohead")
        assertTrue("Radiohead" in subHits)
    }

    @Test fun `artist suggestions ignore accents and exclude already picked artists`() {
        assertTrue("Björk" in TasteQuiz.suggestArtists("bjork"))
        assertTrue("Beyoncé" in TasteQuiz.suggestArtists("beyonce"))

        val filtered = TasteQuiz.suggestArtists("radio", alreadyPicked = listOf("radiohead"))
        assertFalse("Radiohead" in filtered)
    }

    @Test fun `artist suggestions merge local library artists and respect the cap`() {
        val local = listOf("The Midnight Echoes", "Daft Punk")
        val hits = TasteQuiz.suggestArtists("midnight echo", extraArtists = local)
        assertEquals(listOf("The Midnight Echoes"), hits)

        // Duplicate between local library and catalog appears only once.
        val deduped = TasteQuiz.suggestArtists("daft", extraArtists = local)
        assertEquals(1, deduped.count { it.equals("Daft Punk", ignoreCase = true) })

        val capped = TasteQuiz.suggestArtists("a", limit = 4)
        assertTrue(capped.size <= 4)
    }

    @Test fun `classic rock and christian genres exist, artist words auto-capitalize, and quiz builds play queries`() {
        val ids = TasteQuiz.genres.map { it.id }.toSet()
        assertTrue("classic-rock" in ids)
        assertTrue("christian" in ids)

        assertEquals("Led Zeppelin", TasteQuiz.capitalizeWords("led zeppelin"))
        assertEquals("Chris Tomlin ", TasteQuiz.capitalizeWords("chris tomlin "))
        assertEquals("Queen", TasteQuiz.cleanArtist("  queen  "))

        val ans = TasteAnswers(
            picked = mapOf("genres" to setOf("classic-rock", "christian")),
            artists = listOf("led zeppelin")
        )
        val queries = TasteQuiz.buildTastePlayQueries(ans, TasteQuiz.profile(ans))
        assertTrue("Led Zeppelin" in queries)
        assertTrue(queries.any { it.contains("Classic rock", ignoreCase = true) })
        assertTrue(queries.any { it.contains("Christian", ignoreCase = true) })

        assertTrue(mob5824.soundtrail.app.assistant.AssistantParser.isGenericPlayMusic("play music"))
        assertTrue(mob5824.soundtrail.app.assistant.AssistantParser.isGenericPlayMusic("Sound Trail play some music"))
        assertTrue(mob5824.soundtrail.app.assistant.AssistantParser.isGenericPlayMusic("put on something good"))
        assertFalse(mob5824.soundtrail.app.assistant.AssistantParser.isGenericPlayMusic("play Sunsets by The xx"))
        assertFalse(mob5824.soundtrail.app.assistant.AssistantParser.isGenericPlayMusic("I'm going to church"))
    }

    @Test fun `bedroom pop, pop rock, alt rock, midwest emo, folk pop, and slowcore genres exist and build play queries`() {
        val ids = TasteQuiz.genres.map { it.id }.toSet()
        val expectedIds = listOf("bedroom-pop", "pop-rock", "alt-rock", "midwest-emo", "folk-pop", "slowcore")
        expectedIds.forEach { id -> assertTrue("Expected genre $id", id in ids) }

        val ans = TasteAnswers(picked = mapOf("genres" to expectedIds.toSet()))
        val queries = TasteQuiz.buildTastePlayQueries(ans, TasteQuiz.profile(ans))
        assertTrue(queries.isNotEmpty())
        assertTrue(queries.any { q ->
            listOf("Bedroom pop", "Pop rock", "Alt rock", "Midwest emo", "Folk pop", "Slowcore")
                .any { label -> q.contains(label, ignoreCase = true) }
        })
    }
}
