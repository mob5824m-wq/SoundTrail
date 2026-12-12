package mob5824.soundtrail.app.mood

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.taste.TasteAnswers
import mob5824.soundtrail.app.taste.TasteProfile
import mob5824.soundtrail.app.taste.TasteQuiz

/**
 * How a taste profile is allowed to move a mood mix.
 *
 * These are the guarantees that make it safe to apply an entry quiz to a mood engine that was
 * working without it: a skipped quiz changes literally nothing, and an answered one can reorder
 * songs near each other but cannot outvote "I feel sad tonight".
 */
class TasteBiasTest {

    private val sad = MoodProfile(
        id = "sad", label = "Low", blurb = "slow", source = MoodSource.ON_DEVICE,
        confidence = 0.9, valence = 0.16, energy = 0.28, tempo = 74,
        danceability = 0.3, acousticness = 0.62, instrumentalness = 0.35,
        tags = listOf("sad", "soul", "acoustic"),
        searchTerms = listOf("sad songs")
    )

    private fun taste(
        tags: List<String> = emptyList(),
        valence: Double? = null,
        energy: Double? = null
    ) = TasteProfile(
        tags = tags, valenceBias = valence, energyBias = energy,
        genreIds = emptyList(), artists = emptyList(), likesDiscovery = false
    )

    private fun candidate(title: String, tags: List<String>, valence: Double?, energy: Double?) =
        MoodCandidate(
            id = title, title = title, artist = "Artist", url = "ytmusic:track:$title",
            provider = MusicProvider.YOUTUBE_MUSIC, origin = "Pin",
            tags = tags, valence = valence, energy = energy, tempo = 100
        )

    // ----- a skipped quiz changes nothing -----

    @Test fun `no taste profile leaves every score exactly as it was`() {
        val songs = listOf(
            candidate("a", listOf("sad"), 0.16, 0.28),
            candidate("b", listOf("pop"), 0.90, 0.86)
        )
        val without = MoodMixer.build(sad, songs)
        val withNull = MoodMixer.build(sad, songs, taste = null)
        assertEquals(
            without.map { it.score },
            withNull.map { it.score }
        )
    }

    @Test fun `an empty profile is the same as no profile`() {
        val songs = listOf(candidate("a", listOf("sad"), 0.16, 0.28))
        val plain = MoodMixer.build(sad, songs)
        val empty = MoodMixer.build(sad, songs, taste = taste())
        assertEquals(plain.single().score, empty.single().score, 0.0)
    }

    @Test fun `an adjustment of zero means zero`() {
        assertEquals(0.0, TasteBias.adjustment(null, listOf("pop"), 0.9, 0.9), 0.0)
        assertEquals(0.0, TasteBias.adjustment(taste(), listOf("pop"), 0.9, 0.9), 0.0)
    }

    // ----- taste tilts, it does not override -----

    @Test fun `taste can never move a score further than its strength`() {
        // Every leaning at maximum, on a song that agrees with all of them.
        val strong = taste(tags = listOf("pop"), valence = 1.0, energy = 1.0)
        val base = 0.55
        val moved = TasteBias.score(base, strong, listOf("pop"), 1.0, 1.0)
        assertTrue(
            "moved by ${moved - base}, must stay within ${strong.strength}",
            kotlin.math.abs(moved - base) <= strong.strength + 1e-9
        )
    }

    @Test fun `a score never leaves the zero to one range`() {
        val strong = taste(tags = listOf("pop"), valence = -1.0, energy = -1.0)
        assertEquals(1.0, TasteBias.score(1.0, strong, emptyList(), 0.5, 0.5), 0.0)
        assertEquals(0.0, TasteBias.score(0.0, strong, emptyList(), 0.5, 0.5), 0.0)
    }

    @Test fun `an upbeat taste does not turn a sad reading into a happy mix`() {
        // The whole point of "tilt, not override": a listener who loves pop but asked for
        // something low must still get the low song first.
        val lowSong = candidate("low", listOf("sad"), 0.16, 0.28)
        val popSong = candidate("pop", listOf("pop"), 0.90, 0.86)
        val happyTaste = taste(tags = listOf("pop"), valence = 0.9, energy = 0.6)
        val mix = MoodMixer.build(sad, listOf(lowSong, popSong), taste = happyTaste)
        assertEquals("the reading still decides the top of the mix", "low", mix.first().title)
    }

    @Test fun `taste does reorder songs the reading rates the same`() {
        // Two equally good matches for the reading, one of which carries a tag the listener
        // said they love. Taste should decide that tie.
        val plain = candidate("plain", emptyList(), 0.5, 0.5)
        val loved = candidate("loved", listOf("pop"), 0.5, 0.5)
        val mix = MoodMixer.build(sad, listOf(plain, loved), taste = taste(tags = listOf("pop")))
        assertEquals("loved", mix.first().title)
    }

    // ----- unknown is not a match -----

    @Test fun `a song with unknown features is not rewarded for them`() {
        val biased = taste(valence = 1.0, energy = 1.0)
        assertEquals(0.0, TasteBias.adjustment(biased, emptyList(), null, null), 0.0)
    }

    @Test fun `a leaning inside the floor is treated as no leaning`() {
        // "Up and down" averages near zero; that is not a request for anything.
        val neutral = taste(valence = TasteBias.FLOOR / 2, energy = TasteBias.FLOOR / 2)
        assertEquals(0.0, TasteBias.adjustment(neutral, emptyList(), 0.0, 0.0), 0.0)
    }

    // ----- the shared-tag report -----

    @Test fun `shared tags are the intersection, and only from the profile`() {
        // The mood's own order is kept, and tags the mood does not carry are ignored.
        val shared = TasteBias.sharedTags(sad, taste(tags = listOf("soul", "pop", "metal")))
        assertEquals(listOf("soul"), shared)
    }

    @Test fun `a mix row explains a taste match`() {
        val mix = MoodMixer.build(
            sad,
            listOf(candidate("s", listOf("sad"), 0.16, 0.28)),
            taste = taste(tags = listOf("sad"))
        )
        assertTrue(
            "the row should say why it moved: ${mix.single().reasons}",
            mix.single().reasons.any { it.startsWith("taste:") }
        )
    }
}
