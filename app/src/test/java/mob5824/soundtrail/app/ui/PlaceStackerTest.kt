package mob5824.soundtrail.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.integrations.MusicProvider

class PlaceStackerTest {

    private fun pin(
        id: String,
        lat: Double,
        lon: Double,
        place: String = "Blue Bottle Coffee",
        createdAt: Long = 1_000L
    ) = MusicPin(
        id = id,
        title = "Song $id",
        artist = "Artist $id",
        place = place,
        note = "",
        url = "ytmusic:track:dQw4w9WgXcQ",
        provider = MusicProvider.YOUTUBE_MUSIC,
        point = GeoPoint(lat, lon),
        createdAt = createdAt
    )

    @Test fun `co-located pins at the same cafe merge into one Place Stack while distant pins stay separate`() {
        val cafeA = pin("a", 37.77640, -122.42320, place = "Blue Bottle Coffee", createdAt = 100L)
        val cafeB = pin("b", 37.77643, -122.42322, place = "Blue Bottle Coffee", createdAt = 200L)
        val park = pin("c", 37.76940, -122.48620, place = "Golden Gate Park", createdAt = 300L)

        val clusters = PlaceStacker.cluster(
            pins = listOf(cafeA, cafeB, park),
            center = GeoPoint(37.775, -122.44),
            zoom = 13.0,
            widthPx = 800.0,
            heightPx = 800.0,
            clusterRadiusPx = 56.0
        )

        assertEquals(2, clusters.size)
        val stack = clusters.first { it.isStack }
        assertEquals("Blue Bottle Coffee", stack.placeTitle)
        assertEquals(listOf("b", "a"), stack.pins.map { it.id })
        assertTrue(stack.containsPin("a"))
        assertTrue(stack.containsPin("b"))

        val single = clusters.first { !it.isStack }
        assertEquals("c", single.primaryPin.id)
        assertFalse(single.isStack)
    }

    @Test fun `zooming all the way in splits distinct neighbouring spots that do not share a place`() {
        // ~60 meters apart with different place names
        val spot1 = pin("p1", 40.75000, -73.99000, place = "Corner Bakery")
        val spot2 = pin("p2", 40.75055, -73.99000, place = "Bookshop Next Door")
        val center = GeoPoint(40.75027, -73.99000)

        // Zoomed out (zoom 11): both land within 56px on screen -> stacked
        val zoomedOut = PlaceStacker.cluster(
            pins = listOf(spot1, spot2),
            center = center,
            zoom = 11.0,
            widthPx = 800.0,
            heightPx = 800.0,
            clusterRadiusPx = 56.0
        )
        assertEquals(1, zoomedOut.size)
        assertTrue(zoomedOut.single().isStack)

        // Zoomed in past HIGH_ZOOM_SPLIT_THRESHOLD (zoom 18): split into two individual pins
        val zoomedIn = PlaceStacker.cluster(
            pins = listOf(spot1, spot2),
            center = center,
            zoom = 18.0,
            widthPx = 800.0,
            heightPx = 800.0,
            clusterRadiusPx = 56.0
        )
        assertEquals(2, zoomedIn.size)
        assertTrue(zoomedIn.none { it.isStack })
    }
}
