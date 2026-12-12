package mob5824.soundtrail.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.integrations.MusicProvider

/**
 * What a YouTube Music playlist becomes once it is imported.
 *
 * The rules here are the ones a listener would notice if they were wrong: a row that cannot play,
 * a song that arrives twice, or an import that quietly overwrote a playlist they built by hand.
 */
class PlaylistImporterTest {

    private fun track(videoId: String, title: String = "Song $videoId", artist: String = "Artist") =
        ImportTrack(title = title, artist = artist, link = "ytmusic:track:$videoId")

    private fun playlist(name: String) =
        Playlist(id = "p-$name", name = name, items = emptyList(), createdAt = 1L)

    @Test fun `each playable track becomes one row carrying its link`() {
        val import = PlaylistImporter.rows(
            listOf(track("dQw4w9WgXcQ", title = "Never Gonna Give You Up", artist = "Rick Astley")),
            createdAt = 99L
        )
        val row = import.items.single()
        assertEquals("Never Gonna Give You Up", row.title)
        assertEquals("Rick Astley", row.artist)
        assertEquals("ytmusic:track:dQw4w9WgXcQ", row.url)
        assertEquals(MusicProvider.YOUTUBE_MUSIC, row.provider)
        assertEquals(99L, row.createdAt)
        assertEquals(0, import.skipped)
        assertEquals(0, import.duplicates)
    }

    @Test fun `the provider's order is preserved`() {
        val import = PlaylistImporter.rows(
            listOf(track("aaaaaaaaaaa", "First"), track("bbbbbbbbbbb", "Second"), track("ccccccccccc", "Third"))
        )
        assertEquals(listOf("First", "Second", "Third"), import.items.map { it.title })
    }

    @Test fun `a link this app cannot play is skipped, not stored as a dead row`() {
        val import = PlaylistImporter.rows(
            listOf(
                track("aaaaaaaaaaa", "Playable"),
                // An album browse id is a page, not a song.
                ImportTrack("Album page", "Some Album", "ytmusic:track:MPREb_123456"),
                // A legacy web URL is refused by the parser on purpose.
                ImportTrack("Web url", "Some Song", "https://music.youtube.com/watch?v=dQw4w9WgXcQ"),
                // A blank link is not a song either.
                ImportTrack("No link", "Some Song", "")
            )
        )
        assertEquals(listOf("Playable"), import.items.map { it.title })
        assertEquals(3, import.skipped)
    }

    @Test fun `a track with no title is skipped, because there would be nothing to show`() {
        val import = PlaylistImporter.rows(listOf(track("aaaaaaaaaaa", title = "   ")))
        assertTrue(import.isEmpty)
        assertEquals(1, import.skipped)
    }

    @Test fun `the same song twice in one playlist arrives once`() {
        val import = PlaylistImporter.rows(
            listOf(track("aaaaaaaaaaa", "Song"), track("aaaaaaaaaaa", "Song (again)"))
        )
        assertEquals(1, import.items.size)
        assertEquals(1, import.duplicates)
    }

    @Test fun `importing into a playlist that already has the song adds nothing`() {
        val first = PlaylistImporter.rows(listOf(track("aaaaaaaaaaa", "Song")))
        // Re-import the same source into a playlist that now holds the row from the first import.
        val second = PlaylistImporter.rows(
            listOf(track("aaaaaaaaaaa", "Song")),
            existing = first.items
        )
        assertTrue(second.isEmpty)
        assertEquals(1, second.duplicates)
    }

    @Test fun `ids come from the link, so a re-import is stable`() {
        val a = PlaylistImporter.rows(listOf(track("aaaaaaaaaaa"))).items.single()
        val b = PlaylistImporter.rows(listOf(track("aaaaaaaaaaa"))).items.single()
        assertEquals(a.id, b.id)
        // And distinct videos never collide.
        val other = PlaylistImporter.rows(listOf(track("bbbbbbbbbbb"))).items.single()
        assertNotEquals(a.id, other.id)
    }

    @Test fun `case in the stored link does not create a second row`() {
        val upper = ImportTrack("Song", "Artist", "YTMUSIC:TRACK:AAAAAAAAAAA")
        val lower = ImportTrack("Song", "Artist", "ytmusic:track:aaaaaaaaaaa")
        val import = PlaylistImporter.rows(listOf(upper, lower))
        assertEquals(1, import.items.size)
        assertEquals(1, import.duplicates)
    }

    @Test fun `a song with no link of its own is never touched`() {
        // A hand-added row: a name, no link, perhaps attached audio.
        val manual = PlaylistItem(
            id = "manual", title = "Attached audio", artist = "", url = null,
            provider = null, createdAt = 5L, localFile = "1.mp3"
        )
        val import = PlaylistImporter.rows(listOf(track("aaaaaaaaaaa")), existing = listOf(manual))
        // The import contributes only its own row; the manual one is not rewritten by this helper.
        assertEquals(1, import.items.size)
        assertNull(import.items.single().localFile)
    }

    @Test fun `an enormous playlist is capped rather than slowing the app down`() {
        val many = (0 until 20).map { index ->
            track("aaaaaaaaaa$index".takeLast(11))
        }
        val import = PlaylistImporter.rows(many, maxItems = 5)
        assertEquals(5, import.items.size)
    }

    @Test fun `a name that is already taken is tagged with the provider`() {
        val existing = listOf(playlist("Road trip"))
        assertEquals(
            "Road trip (YouTube Music)",
            PlaylistImporter.importedName("Road trip", MusicProvider.YOUTUBE_MUSIC, existing)
        )
    }

    @Test fun `a free name is used as it is`() {
        assertEquals(
            "Chill mix",
            PlaylistImporter.importedName("Chill mix", MusicProvider.YOUTUBE_MUSIC, listOf(playlist("Other")))
        )
    }

    @Test fun `a second clash is numbered rather than overwriting`() {
        val existing = listOf(playlist("Road trip"), playlist("Road trip (YouTube Music)"))
        assertEquals(
            "Road trip (YouTube Music 2)",
            PlaylistImporter.importedName("Road trip", MusicProvider.YOUTUBE_MUSIC, existing)
        )
    }

    @Test fun `an unnamed source still gets a usable name`() {
        assertEquals(
            "YouTube Music playlist",
            PlaylistImporter.importedName("   ", MusicProvider.YOUTUBE_MUSIC, emptyList())
        )
    }

    @Test fun `a long name is trimmed to what the store accepts`() {
        val long = "x".repeat(200)
        val name = PlaylistImporter.importedName(long, MusicProvider.YOUTUBE_MUSIC, emptyList())
        assertEquals(PlaylistImporter.MAX_NAME_LENGTH, name.length)
    }
}
