package mob5824.soundtrail.app.data

import mob5824.soundtrail.app.integrations.MusicProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PassportTest {

    private fun samplePin(id: String, title: String, lat: Double, lon: Double, url: String) = MusicPin(
        id = id,
        title = title,
        artist = "M83",
        place = "Sunset Overlook",
        note = "Golden hour",
        url = url,
        provider = MusicProvider.YOUTUBE_MUSIC,
        point = GeoPoint(lat, lon),
        createdAt = 1_700_000_000_000L,
        icon = PinIcon.PARK
    )

    @Test fun `compact Passport round-trips pins, trails, and referenced leg playlists`() {
        val pinA = samplePin("p1", "Midnight City", 40.7501, -73.9902, "ytmusic:track:dX3k_QDnzHE")
        val pinB = samplePin("p2", "Wait", 40.7555, -73.9851, "ytmusic:track:lAwYodrBr2Q")
        val legPlaylist = Playlist(
            id = "pl-drive",
            name = "Evening Drive",
            items = listOf(
                PlaylistItem(
                    id = "it1",
                    title = "Outro",
                    artist = "M83",
                    url = "ytmusic:track:1DJ3-GlRdIg",
                    provider = MusicProvider.YOUTUBE_MUSIC,
                    createdAt = 1_700_000_000_000L
                )
            ),
            createdAt = 1_700_000_000_000L
        )
        val unreferencedPlaylist = Playlist(
            id = "pl-other",
            name = "Unrelated",
            items = listOf(
                PlaylistItem(
                    id = "it2",
                    title = "Other",
                    artist = "Artist",
                    url = "ytmusic:track:abcDEF12345",
                    provider = MusicProvider.YOUTUBE_MUSIC,
                    createdAt = 1_700_000_000_000L
                )
            ),
            createdAt = 1_700_000_000_000L
        )
        val trail = SoundTrail(
            id = "tr1",
            name = "Sunset Loop",
            note = "Best at dusk",
            pinIds = listOf("p1", "p2"),
            createdAt = 1_700_000_000_000L,
            legs = listOf(TrailLeg(fromPinId = "p1", toPinId = "p2", playlistId = "pl-drive"))
        )

        val encoded = PassportFormat.encodeCompact(
            pins = listOf(pinA, pinB),
            trails = listOf(trail),
            playlists = listOf(legPlaylist, unreferencedPlaylist)
        )
        assertTrue(encoded.startsWith(PassportFormat.URI_PREFIX))
        assertTrue(PassportFormat.fitsInQr(encoded))
        assertTrue(PassportFormat.looksLikePassport("Check out my Passport: $encoded"))

        val parsed = PassportFormat.parse("Check out my Passport: $encoded")
        assertNotNull(parsed)
        assertEquals(2, parsed!!.pins.size)
        assertEquals("Midnight City", parsed.pins[0].title)
        assertEquals(PinIcon.PARK, parsed.pins[0].icon)
        assertEquals(1, parsed.trails.size)
        assertEquals("Sunset Loop", parsed.trails[0].name)
        assertEquals(1, parsed.trails[0].legs.size)
        assertEquals("pl-drive", parsed.trails[0].legs[0].playlistId)
        assertEquals(1, parsed.playlists.size)
        assertEquals("Evening Drive", parsed.playlists[0].name)
    }

    @Test fun `Passport export strips non-opaque URLs and credentials`() {
        val sneakyPin = samplePin(
            id = "p-bad",
            title = "Secret",
            lat = 40.75,
            lon = -73.99,
            url = "https://my-jellyfin.example.com/Items/123?api_key=SUPERSECRET"
        )
        val json = PassportFormat.toJson(listOf(sneakyPin), emptyList(), emptyList())
        assertFalse(json.contains("SUPERSECRET"))
        assertFalse(json.contains("https://"))

        val parsed = PassportFormat.parse(json)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.pins.size)
        assertEquals("", parsed.pins[0].url)
    }

    @Test fun `Passport JSON export round-trips directly and rejects garbage input`() {
        val pin = samplePin("p1", "Midnight City", 40.75, -73.99, "ytmusic:track:dX3k_QDnzHE")
        val json = PassportFormat.toJson(listOf(pin), emptyList(), emptyList())
        assertTrue(PassportFormat.looksLikePassport(json))
        val parsed = PassportFormat.parse(json)
        assertNotNull(parsed)
        assertEquals("Midnight City", parsed!!.pins.single().title)

        assertNull(PassportFormat.parse("not a passport"))
        assertNull(PassportFormat.parse("soundtrail://passport/%%%invalid%%%"))
    }
}
