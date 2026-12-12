package mob5824.soundtrail.app.integrations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.MainSources
import mob5824.soundtrail.app.integrations.youtube.YouTubeMusicApi

/**
 * What each search filter means to each provider.
 *
 * The filter is a small type, but getting it wrong is not small: asking Jellyfin for `Audio` under
 * an "Albums" chip would quietly return songs, and asking YouTube Music for an album page and
 * offering it as a playable row would be a dead end. These tests pin the vocabulary both ways.
 */
class SearchFilterTest {

    @Test fun `the three filters are the ones a listener was offered`() {
        assertEquals(
            listOf("Songs", "Artists", "Albums"),
            MusicSearchFilter.entries.map { it.label }
        )
    }

    @Test fun `a song search is still the plain audio search`() {
        assertEquals(listOf("Audio"), MusicSearchFilter.SONG.jellyfinTypes)
        assertEquals(YouTubeMusicApi.MODE_SONGS, MusicSearchFilter.SONG.youTubeMode)
        assertFalse(MusicSearchFilter.SONG.opensACollection)
    }

    @Test fun `an artist search asks jellyfin for artists, not audio`() {
        assertEquals(listOf("MusicArtist"), MusicSearchFilter.ARTIST.jellyfinTypes)
        assertEquals(YouTubeMusicApi.MODE_ARTISTS, MusicSearchFilter.ARTIST.youTubeMode)
        assertTrue(MusicSearchFilter.ARTIST.opensACollection)
    }

    @Test fun `an album search asks jellyfin for albums, not audio`() {
        assertEquals(listOf("MusicAlbum"), MusicSearchFilter.ALBUM.jellyfinTypes)
        assertEquals(YouTubeMusicApi.MODE_ALBUMS, MusicSearchFilter.ALBUM.youTubeMode)
        assertTrue(MusicSearchFilter.ALBUM.opensACollection)
    }

    @Test fun `no filter ever widens a jellyfin search beyond one item type`() {
        // A search that asked for several types at once would mix playable songs into a list of
        // collections, and the caller could not tell them apart.
        MusicSearchFilter.entries.forEach { filter ->
            assertEquals(1, filter.jellyfinTypes.size)
        }
    }

    // ----- the query strings each provider is actually sent -----

    private val userId = "0123456789abcdef0123456789abcdef"

    @Test fun `a jellyfin search asks for the filter's own item type`() {
        val songs = JellyfinApi.searchPath(userId, "motion", filter = MusicSearchFilter.SONG)
        assertTrue(songs.contains("includeItemTypes=Audio"))
        // The original song search narrowed to audio media as well; that must not be lost.
        assertTrue(songs.contains("&mediaTypes=Audio"))

        val artists = JellyfinApi.searchPath(userId, "motion", filter = MusicSearchFilter.ARTIST)
        assertTrue(artists.contains("includeItemTypes=MusicArtist"))
        assertFalse(artists.contains("includeItemTypes=Audio"))

        val albums = JellyfinApi.searchPath(userId, "motion", filter = MusicSearchFilter.ALBUM)
        assertTrue(albums.contains("includeItemTypes=MusicAlbum"))
        assertFalse(albums.contains("includeItemTypes=Audio"))
    }

    @Test fun `only the song search narrows to audio media`() {
        // The original search sent mediaTypes=Audio; losing it would let the server return video
        // containers typed as audio. The collection searches have no media type to narrow to.
        assertTrue(
            JellyfinApi.searchPath(userId, "x", filter = MusicSearchFilter.SONG)
                .contains("mediaTypes=Audio")
        )
        assertFalse(
            JellyfinApi.searchPath(userId, "x", filter = MusicSearchFilter.ALBUM)
                .contains("mediaTypes=Audio")
        )
        assertFalse(
            JellyfinApi.searchPath(userId, "x", filter = MusicSearchFilter.ARTIST)
                .contains("mediaTypes=Audio")
        )
    }

    @Test fun `the search term is still encoded, whatever the filter`() {
        val path = JellyfinApi.searchPath(userId, "AC/DC & friends", filter = MusicSearchFilter.ARTIST)
        assertTrue(path.contains("searchTerm=AC%2FDC+%26+friends"))
        // An unencoded slash would read as a different route to the server.
        assertFalse(path.contains("AC/DC"))
    }

    @Test fun `a song search is unchanged for callers that do not name a filter`() {
        assertEquals(
            JellyfinApi.searchPath(userId, "motion"),
            JellyfinApi.searchPath(userId, "motion", filter = MusicSearchFilter.SONG)
        )
    }

    @Test fun `every filter's query is still scoped to the signed-in user`() {
        MusicSearchFilter.entries.forEach { filter ->
            val path = JellyfinApi.searchPath(userId, "x", filter = filter)
            assertTrue("$filter must stay under /Users/<id>/", path.startsWith("/Users/$userId/Items?"))
        }
    }

    // ----- the pinned "never bypass a refusal" decision -----

    @Test fun `nothing in the search filter path deciphers signatures or harvests cookies`() {
        // AGENTS.md pins that provider refusals are surfaced, never worked around. A filter is a
        // query, not a bypass, and this keeps it that way.
        val service = MainSources.read("integrations/YouTubeMusicService.kt")
        listOf("signatureCipher", "n-transform", "poToken", "PO_TOKEN", "Cookie", "SAPISID")
            .forEach { forbidden ->
                assertFalse(
                    "the YouTube Music search path must not contain $forbidden",
                    service.contains(forbidden)
                )
            }
    }
}
