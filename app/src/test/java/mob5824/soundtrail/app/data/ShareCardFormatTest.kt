package mob5824.soundtrail.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.integrations.MusicProvider

class ShareCardFormatTest {

    private fun samplePin(
        id: String,
        title: String,
        lat: Double = 47.6062,
        lon: Double = -122.3321,
        autoPlay: Boolean = true
    ) = MusicPin(
        id = id,
        title = title,
        artist = "Boards of Canada",
        place = "Pike Place Overlook",
        note = "Fog over Elliott Bay",
        url = "ytmusic:track:dQw4w9WgXcQ",
        provider = MusicProvider.YOUTUBE_MUSIC,
        point = GeoPoint(lat, lon),
        createdAt = 1_710_000_000_000L,
        autoPlayOnArrival = autoPlay
    )

    @Test fun `single pin share card round-trips and never exports pre-approval flags`() {
        val pin = samplePin("pin-1", "Dayvan Cowboy", autoPlay = true)
        val json = ShareCardFormat.exportPin(pin, exportedAt = 42L)

        assertTrue(ShareCardFormat.isShareDocument(json))
        assertFalse("pre-approval must never leave the device", json.contains("autoPlayOnArrival"))

        val parsed = ShareCardFormat.parse(json)
        assertEquals(1, parsed.pins.size)
        assertTrue(parsed.trails.isEmpty())
        val imported = parsed.pins.single()
        assertEquals("pin-1", imported.id)
        assertEquals("Dayvan Cowboy", imported.title)
        assertEquals("Pike Place Overlook", imported.place)
        assertEquals("Fog over Elliott Bay", imported.note)
        assertEquals("ytmusic:track:dQw4w9WgXcQ", imported.url)
        assertFalse(imported.autoPlayOnArrival)
    }

    @Test fun `trail share card preserves ordered route stops and drops missing pin references`() {
        val p1 = samplePin("p1", "First Stop", lat = 47.6062, lon = -122.3321)
        val p2 = samplePin("p2", "Second Stop", lat = 47.6100, lon = -122.3400)
        val trail = SoundTrail(
            id = "trail-99",
            name = "Waterfront Sunset",
            note = "Walk north along the pier",
            pinIds = listOf("p2", "missing-id", "p1"),
            createdAt = 1_710_000_500_000L
        )
        val json = ShareCardFormat.exportTrail(trail, listOf(p1, p2), exportedAt = 99L)
        assertTrue(ShareCardFormat.isShareDocument(json))

        val parsed = ShareCardFormat.parse(json)
        assertEquals(2, parsed.pins.size)
        assertEquals(1, parsed.trails.size)
        val restoredTrail = parsed.trails.single()
        assertEquals("Waterfront Sunset", restoredTrail.name)
        assertEquals(listOf("p2", "p1"), restoredTrail.pinIds)
    }

    @Test fun `safeFileSlug produces clean lowercase filenames`() {
        assertEquals("rainy-seattle-walk", ShareCardFormat.safeFileSlug("  Rainy Seattle Walk! "))
        assertEquals("soundtrail", ShareCardFormat.safeFileSlug("???"))
    }
}
