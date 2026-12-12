package mob5824.soundtrail.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.integrations.MusicSearchFilter

/**
 * The words the search filter puts on screen.
 *
 * Small, but wrong wording here is misleading rather than merely ugly: telling someone their album
 * search will "open an album" when the app is about to show them a flat list of songs is the kind
 * of thing a listener only finds out by tapping.
 */
class SearchFilterTextTest {

    @Test fun `each filter gets its own prompt`() {
        assertEquals("Song, artist, or album", filterPlaceholder(MusicSearchFilter.SONG))
        assertEquals("Artist name", filterPlaceholder(MusicSearchFilter.ARTIST))
        assertEquals("Album name", filterPlaceholder(MusicSearchFilter.ALBUM))
    }

    @Test fun `an empty result names what was looked for`() {
        assertEquals("No songs found. Try another search.", emptySearchMessage(MusicSearchFilter.SONG))
        assertEquals("No artists found. Try another search.", emptySearchMessage(MusicSearchFilter.ARTIST))
        assertEquals("No albums found. Try another search.", emptySearchMessage(MusicSearchFilter.ALBUM))
    }

    @Test fun `a song search needs no explanation, so it gets none`() {
        assertEquals("", filterHint(MusicProvider.YOUTUBE_MUSIC, MusicSearchFilter.SONG))
        assertEquals("", filterHint(MusicProvider.JELLYFIN, MusicSearchFilter.SONG))
    }

    @Test fun `the youtube hint says the rows will be songs, not a page`() {
        val hint = filterHint(MusicProvider.YOUTUBE_MUSIC, MusicSearchFilter.ALBUM)
        assertTrue(hint.contains("songs"))
        assertTrue(hint.contains("no sign-in"))
    }

    @Test fun `the jellyfin hint says a collection opens on the server`() {
        val hint = filterHint(MusicProvider.JELLYFIN, MusicSearchFilter.ARTIST)
        assertTrue(hint.contains("finds artists in your library"))
        assertTrue(hint.contains("server"))
        // It must not imply the app will play a collection.
        assertFalse(hint.contains("play"))
    }
}
