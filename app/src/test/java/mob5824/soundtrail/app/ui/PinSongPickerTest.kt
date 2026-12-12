package mob5824.soundtrail.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.integrations.TrackResult

class PinSongPickerTest {

    private fun track(
        id: String,
        title: String,
        artist: String,
        durationMs: Long? = 210_000L
    ): TrackResult = TrackResult(
        title = title,
        artist = artist,
        url = "ytmusic:track:$id",
        provider = MusicProvider.YOUTUBE_MUSIC,
        durationMs = durationMs
    )

    @Test fun `queries are trimmed, collapsed, and gated at two characters`() {
        assertEquals("daft punk", PinSongPicker.normalizeQuery("  daft   punk \n "))
        assertFalse(PinSongPicker.shouldAutoSearch(""))
        assertFalse(PinSongPicker.shouldAutoSearch("   "))
        assertFalse(PinSongPicker.shouldAutoSearch("a"))
        assertTrue(PinSongPicker.shouldAutoSearch("ab"))
        assertTrue(PinSongPicker.shouldAutoSearch("  ab  "))
    }

    @Test fun `typing extra words immediately narrows cached results before the next fetch`() {
        val fetchedForQueen = listOf(
            track("aaaaaaaaaaa", "Bohemian Rhapsody", "Queen"),
            track("bbbbbbbbbbb", "Killer Queen", "Queen"),
            track("ccccccccccc", "Don't Stop Me Now", "Queen")
        )

        val narrowed = PinSongPicker.narrow(
            candidates = fetchedForQueen,
            query = "queen kill",
            fetchedForQuery = "queen"
        )

        assertEquals(listOf("Killer Queen"), narrowed.map { it.title })
    }

    @Test fun `an exact fetch preserves server typo corrections while ranking tighter matches first`() {
        val returned = listOf(
            track("11111111111", "Bohemian Rhapsody (Live)", "Queen"),
            track("22222222222", "Bohemian Rhapsody", "Queen")
        )

        // User typed a typo that YouTube Music auto-corrected on the server.
        val typoMatches = PinSongPicker.narrow(
            candidates = returned,
            query = "bohemain rapsody",
            fetchedForQuery = "bohemain rapsody"
        )
        assertEquals(2, typoMatches.size)

        // Exact title match ranks above longer variants when the query matches.
        val exactRanked = PinSongPicker.narrow(
            candidates = returned,
            query = "bohemian rhapsody",
            fetchedForQuery = "bohemian rhapsody"
        )
        assertEquals("Bohemian Rhapsody", exactRanked.first().title)
    }

    @Test fun `duplicate track urls are collapsed and dropdown size is capped`() {
        val dupes = (1..12).map { i ->
            val id = String.format("%011d", i)
            track(id, "Song $i", "Artist")
        } + track("00000000001", "Song 1 duplicate", "Artist")

        val narrowed = PinSongPicker.narrow(
            candidates = dupes,
            query = "song",
            fetchedForQuery = "song",
            limit = PinSongPicker.MAX_DROPDOWN_RESULTS
        )

        assertEquals(PinSongPicker.MAX_DROPDOWN_RESULTS, narrowed.size)
        assertEquals(narrowed.size, narrowed.map { it.url }.toSet().size)
    }

    @Test fun `bestCachedCandidates picks the longest related prefix before falling back`() {
        val queen = listOf(track("aaaaaaaaaaa", "Bohemian Rhapsody", "Queen"))
        val queenKi = listOf(track("bbbbbbbbbbb", "Killer Queen", "Queen"))
        val cache = linkedMapOf(
            "queen" to queen,
            "queen ki" to queenKi
        )

        val (exactPool, exactKey) = PinSongPicker.bestCachedCandidates(
            query = "Queen",
            cache = cache,
            fallbackCandidates = emptyList(),
            fallbackQuery = ""
        )
        assertEquals(queen, exactPool)
        assertEquals("queen", exactKey)

        val (prefixPool, prefixKey) = PinSongPicker.bestCachedCandidates(
            query = "queen killer",
            cache = cache,
            fallbackCandidates = emptyList(),
            fallbackQuery = ""
        )
        assertEquals(queenKi, prefixPool)
        assertEquals("queen ki", prefixKey)
    }

    @Test fun `duration formatting omits missing or zero lengths`() {
        assertNull(PinSongPicker.formatDuration(null))
        assertNull(PinSongPicker.formatDuration(0L))
        assertNull(PinSongPicker.formatDuration(-5_000L))
        assertEquals("0:09", PinSongPicker.formatDuration(9_000L))
        assertEquals("3:42", PinSongPicker.formatDuration(222_000L))
    }
}
