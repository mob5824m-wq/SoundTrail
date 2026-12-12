package mob5824.soundtrail.app.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.data.Playlist
import mob5824.soundtrail.app.data.PlaylistItem
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.playback.LibraryMedia

class PinArrivalPolicyTest {

    private val gymPoint = GeoPoint(40.7500, -73.9900)
    private val nearGym = GeoPoint(40.7503, -73.9900)       // ~33 m away (inside 120 m arrival)
    private val driftAtGym = GeoPoint(40.7514, -73.9900)    // ~155 m away (between 120 m and 220 m)
    private val farFromGym = GeoPoint(40.7600, -73.9900)    // ~1.11 km away (outside 220 m exit)

    private fun pin(
        id: String,
        title: String,
        place: String,
        point: GeoPoint,
        createdAt: Long = 1_700_000_000_000L,
        autoPlay: Boolean = false
    ) = MusicPin(
        id = id,
        title = title,
        artist = "Artist",
        place = place,
        note = "",
        url = "ytmusic:track:dQw4w9WgXcQ",
        provider = MusicProvider.YOUTUBE_MUSIC,
        point = point,
        createdAt = createdAt,
        autoPlayOnArrival = autoPlay
    )

    private val gymPlaylist = Playlist(
        id = "pl-gym",
        name = "Heavy Lift",
        createdAt = 1_700_000_000_000L,
        place = "Gym",
        items = listOf(
            PlaylistItem(
                id = "s-1",
                title = "Power",
                artist = "Runner",
                url = "ytmusic:track:dQw4w9WgXcQ",
                provider = MusicProvider.YOUTUBE_MUSIC,
                createdAt = 1L
            ),
            PlaylistItem(
                id = "s-2",
                title = "Second Wind",
                artist = "Runner",
                url = "jellyfin:item:4cOdK2wGLETKBW3PvgPWqT",
                provider = MusicProvider.JELLYFIN,
                createdAt = 2L
            )
        )
    )

    @Test fun `arriving at an unapproved pin asks a question offering that place's linked playlist`() {
        val gymPin = pin("p1", "Warmup Song", "Gym", gymPoint, autoPlay = false)
        val now = 1_700_100_000_000L

        val outcome = PinArrivalPolicy.evaluate(
            location = nearGym,
            pins = listOf(gymPin),
            playlists = listOf(gymPlaylist),
            previousInsidePinIds = emptySet(),
            nowMs = now,
            lastFiredAt = { null }
        )

        val decision = outcome.decision
        assertNotNull(decision)
        assertFalse(decision!!.autoPlay)
        assertTrue(decision.matchedSavedPlaylist)
        assertEquals("Heavy Lift", decision.playlistLabel)
        assertEquals("Arrived at Gym", decision.notificationTitle)
        assertTrue(
            "Prompt must ask a question: ${decision.notificationBody}",
            decision.notificationBody.startsWith("Want to play") && decision.notificationBody.endsWith("?")
        )
        assertEquals(listOf("Power", "Second Wind"), decision.entries.map { it.title })
        assertTrue("p1" in outcome.insidePinIds)
    }

    @Test fun `arriving at a pre-approved pin marks autoPlay true and resolves the place playlist`() {
        val approvedGymPin = pin("p1", "Warmup Song", "Gym", gymPoint, autoPlay = true)
        val now = 1_700_100_000_000L

        val outcome = PinArrivalPolicy.evaluate(
            location = nearGym,
            pins = listOf(approvedGymPin),
            playlists = listOf(gymPlaylist),
            previousInsidePinIds = emptySet(),
            nowMs = now,
            lastFiredAt = { null }
        )

        val decision = outcome.decision
        assertNotNull(decision)
        assertTrue(decision!!.autoPlay)
        assertEquals("Arrived at Gym", decision.notificationTitle)
        assertTrue(decision.notificationBody.contains("automatically"))
        assertEquals(2, decision.entries.size)
    }

    @Test fun `multiple pins at the same place cluster into one prompt starting with the nearest pin`() {
        val cafePinA = pin("c1", "Morning Coffee", "Bean & Leaf Café", gymPoint)
        val cafePinB = pin("c2", "Rainy Window", "Bean & Leaf Café", GeoPoint(40.7509, -73.9900))
        val now = 1_700_100_000_000L

        val outcome = PinArrivalPolicy.evaluate(
            location = nearGym,
            pins = listOf(cafePinB, cafePinA),
            playlists = emptyList(),
            previousInsidePinIds = emptySet(),
            nowMs = now,
            lastFiredAt = { null }
        )

        val decision = outcome.decision
        assertNotNull(decision)
        assertEquals("c1", decision!!.pin.id)
        assertEquals(setOf("c1", "c2"), decision.clusterPinIds.toSet())
        assertEquals(setOf("c1", "c2"), outcome.insidePinIds)
        assertEquals(listOf("Morning Coffee", "Rainy Window"), decision.entries.map { it.title })
        assertTrue(decision.notificationBody.contains("Bean & Leaf Café playlist (2 songs)?"))
    }

    @Test fun `generic Somewhere special pins do not pull unrelated unnamed pins from across town`() {
        val hereUnnamed = pin("u1", " Pier Song", "Somewhere special", gymPoint)
        val farUnnamed = pin("u2", "Other Side of Town", "Somewhere special", farFromGym)
        val now = 1_700_100_000_000L

        val decision = PinArrivalPolicy.resolveForPin(
            pin = hereUnnamed,
            pins = listOf(hereUnnamed, farUnnamed),
            playlists = emptyList()
        )

        assertNotNull(decision)
        assertEquals(listOf(LibraryMedia.song("u1")), decision!!.entries.map { it.mediaId })
        assertEquals("Arrived at your soundspot", decision.notificationTitle)
        assertTrue(decision.notificationBody.endsWith("?"))
    }

    @Test fun `enter-exit hysteresis and cooldown prevent repeat alerts from indoor GPS drift`() {
        val gymPin = pin("p1", "Warmup Song", "Gym", gymPoint)
        val fired = HashMap<String, Long>()
        var t = 1_700_100_000_000L

        // 1. Enter within 120 m -> fires once.
        val first = PinArrivalPolicy.evaluate(
            location = nearGym,
            pins = listOf(gymPin),
            playlists = listOf(gymPlaylist),
            previousInsidePinIds = emptySet(),
            nowMs = t,
            lastFiredAt = { fired[it] }
        )
        assertNotNull(first.decision)
        fired["p1"] = t

        // 2. GPS drifts to 155 m (past 120 m enter, still inside 220 m exit) 40 minutes later -> stays occupied, does NOT re-fire.
        t += 40 * 60_000L
        val drifted = PinArrivalPolicy.evaluate(
            location = driftAtGym,
            pins = listOf(gymPin),
            playlists = listOf(gymPlaylist),
            previousInsidePinIds = first.insidePinIds,
            nowMs = t,
            lastFiredAt = { fired[it] }
        )
        assertNull(drifted.decision)
        assertTrue("p1" in drifted.insidePinIds)

        // 3. Leave beyond 220 m -> clears occupancy.
        t += 5 * 60_000L
        val departed = PinArrivalPolicy.evaluate(
            location = farFromGym,
            pins = listOf(gymPin),
            playlists = listOf(gymPlaylist),
            previousInsidePinIds = drifted.insidePinIds,
            nowMs = t,
            lastFiredAt = { fired[it] }
        )
        assertNull(departed.decision)
        assertTrue(departed.insidePinIds.isEmpty())

        // 4. Return after cooldown has elapsed -> fires cleanly again!
        t += 5 * 60_000L
        val returned = PinArrivalPolicy.evaluate(
            location = nearGym,
            pins = listOf(gymPin),
            playlists = listOf(gymPlaylist),
            previousInsidePinIds = departed.insidePinIds,
            nowMs = t,
            lastFiredAt = { fired[it] }
        )
        assertNotNull(returned.decision)
    }

    @Test fun `a pin created right where the listener is standing seeds as present without pinging`() {
        val now = 1_700_100_000_000L
        val brandNewPin = pin("new1", "Right Now", "Park Bench", nearGym, createdAt = now - 10_000L)

        val outcome = PinArrivalPolicy.evaluate(
            location = nearGym,
            pins = listOf(brandNewPin),
            playlists = emptyList(),
            previousInsidePinIds = emptySet(),
            nowMs = now,
            lastFiredAt = { null }
        )

        assertNull("A pin created moments ago at the current spot must not immediately fire an arrival alert", outcome.decision)
        assertTrue("new1" in outcome.insidePinIds)
    }

    @Test fun `arrival stays quiet when that place's playlist is already playing`() {
        val gymPin = pin("p1", "Warmup Song", "Gym", gymPoint, autoPlay = true)
        val now = 1_700_100_000_000L

        val outcome = PinArrivalPolicy.evaluate(
            location = nearGym,
            pins = listOf(gymPin),
            playlists = listOf(gymPlaylist),
            previousInsidePinIds = emptySet(),
            nowMs = now,
            lastFiredAt = { null },
            activePlayingMediaIds = setOf(LibraryMedia.song("s-1"), LibraryMedia.song("s-2"))
        )

        assertNull(outcome.decision)
        assertTrue("p1" in outcome.insidePinIds)
    }
}
