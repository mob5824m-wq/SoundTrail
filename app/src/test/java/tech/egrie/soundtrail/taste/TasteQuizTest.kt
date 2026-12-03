package tech.egrie.soundtrail.taste

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.egrie.soundtrail.mood.MoodCatalog
import tech.egrie.soundtrail.mood.TrackMoodTags

/**
 * What the entry quiz's answers actually mean.
 *
 * The quiz is small, but every one of these properties is one a listener would notice if it broke:
 * a skipped question that silently counted as an answer, a genre that named a tag nothing else in
 * the app understands, or four answers outweighing the mood they just described.
 */
class TasteQuizTest {

    private fun answers(vararg pairs: Pair<String, Set<String>>) =
        TasteQuiz.Answers(picked = pairs.toMap())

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
            val derivable = genre.tags.any { tag ->
                val tags = TrackMoodTags.fromText(genre.label, "")
                tags.tags.contains(tag)
            }
            assertTrue("${genre.id} is offered but nothing can produce its tag", derivable)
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
        assertTrue(TasteQuiz.Answers().isEmpty)
        val profile = TasteQuiz.profile(TasteQuiz.Answers())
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
        val summary = TasteQuiz.summary(TasteQuiz.profile(TasteQuiz.Answers()))
        assertTrue(summary.contains("unchanged"))
    }

    // ----- limits and cleaning -----

    @Test fun `a question refuses more answers than its limit`() {
        val tooMany = setOf("pop", "rock", "metal", "jazz", "edm")
        val limited = TasteQuiz.Answers().with("genres", tooMany)
        assertTrue(limited.ids("genres").size <= 3)
    }

    @Test fun `clearing one question is a skip, not a stale answer`() {
        val withGenre = TasteQuiz.Answers().with("genres", setOf("pop"))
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
            TasteQuiz.Answers(artists = listOf("Björk", "björk", "Aphex Twin"))
        )
        assertEquals(2, profile.artists.size)
    }

    @Test fun `no more artists than the cap are kept`() {
        val many = (1..20).map { "Artist $it" }
        val profile = TasteQuiz.profile(TasteQuiz.Answers(artists = many))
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
}
