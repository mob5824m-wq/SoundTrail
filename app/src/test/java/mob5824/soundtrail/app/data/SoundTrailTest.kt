package mob5824.soundtrail.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.integrations.MusicProvider

class SoundTrailTest {

    private fun pin(id: String, lat: Double, lon: Double) = MusicPin(
        id = id,
        title = "Song $id",
        artist = "Artist $id",
        place = "Stop $id",
        note = "",
        url = "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
        provider = MusicProvider.YOUTUBE_MUSIC,
        point = GeoPoint(lat, lon),
        createdAt = 1_700_000_000_000L
    )

    @Test fun `orderedPins keeps route order, deduplicates, and drops missing pins`() {
        val p1 = pin("a", 43.650, -79.380)
        val p2 = pin("b", 43.655, -79.380)
        val p3 = pin("c", 43.660, -79.380)
        val trail = SoundTrail("t1", "Harbour walk", "", listOf("c", "missing", "a", "c", "b"), 1L)

        val ordered = SoundTrailLogic.orderedPins(trail, listOf(p1, p2, p3))
        assertEquals(listOf("c", "a", "b"), ordered.map { it.id })
    }

    @Test fun `totalDistanceMeters sums consecutive segments along the route`() {
        val stops = listOf(
            pin("a", 43.6500, -79.3800),
            pin("b", 43.6550, -79.3800),
            pin("c", 43.6600, -79.3800)
        )
        val dist = SoundTrailLogic.totalDistanceMeters(stops)
        // ~0.01 deg latitude is roughly 1.11 km.
        assertTrue("expected ~1110m, got $dist", dist in 1050.0..1180.0)
        assertEquals(0.0, SoundTrailLogic.totalDistanceMeters(stops.take(1)), 0.001)
    }

    @Test fun `formatTrailDistance renders meters and kilometers cleanly`() {
        assertEquals("420 m", SoundTrailLogic.formatTrailDistance(420.4))
        assertEquals("2.4 km", SoundTrailLogic.formatTrailDistance(2410.0))
    }

    @Test fun `nextStopForLocation advances when listener arrives at an upcoming stop`() {
        val stops = listOf(
            pin("a", 43.6500, -79.3800),
            pin("b", 43.6550, -79.3800),
            pin("c", 43.6600, -79.3800)
        )
        // Standing right on stop 0 before starting -> advances to 0
        assertEquals(0, SoundTrailLogic.nextStopForLocation(stops, GeoPoint(43.6500, -79.3800), -1))
        // Still at stop 0 -> does not re-trigger stop 0
        assertNull(SoundTrailLogic.nextStopForLocation(stops, GeoPoint(43.6500, -79.3800), 0))
        // Walked close to stop 1 (~11m away) -> advances to 1
        assertEquals(1, SoundTrailLogic.nextStopForLocation(stops, GeoPoint(43.6551, -79.3800), 0))
        // Far away from all upcoming stops -> null
        assertNull(SoundTrailLogic.nextStopForLocation(stops, GeoPoint(43.7000, -79.4000), 1))
        // Already at final stop -> null
        assertNull(SoundTrailLogic.nextStopForLocation(stops, GeoPoint(43.6600, -79.3800), 2))
    }

    @Test fun `progress reports next stop title, distance and route completion for hands-free walk mode`() {
        val stops = listOf(
            pin("a", 43.6500, -79.3800),
            pin("b", 43.6550, -79.3800),
            pin("c", 43.6600, -79.3800)
        )
        val trail = SoundTrail("t1", "Harbour walk", "", listOf("a", "b", "c"), 1L)

        val midWalk = SoundTrailLogic.progress(
            trail = trail,
            stops = stops,
            currentStopIndex = 0,
            location = GeoPoint(43.6500, -79.3800)
        )
        assertEquals(1, midWalk.nextStopIndex)
        assertEquals("Song b", midWalk.nextStopTitle)
        assertTrue((midWalk.distanceToNextMeters ?: 0.0) in 520.0..590.0)
        val summary = midWalk.summaryLine(handsFreeGps = true)
        assertTrue(summary.contains("Hands-free GPS"))
        assertTrue(summary.contains("Stop 2/3"))
        assertTrue(summary.contains("Song b at Stop b"))

        val completed = SoundTrailLogic.progress(
            trail = trail,
            stops = stops,
            currentStopIndex = 2,
            location = GeoPoint(43.6600, -79.3800)
        )
        assertTrue(completed.finished)
        assertNull(completed.nextStopIndex)
        assertEquals("Route complete · all 3 stops reached", completed.summaryLine(handsFreeGps = true))
    }

    @Test fun `buildTrailQueue interleaves each stop with any separate between-pins playlist`() {
        val p1 = pin("a", 43.6500, -79.3800)
        val p2 = pin("b", 43.6550, -79.3800)
        val betweenPlaylist = Playlist(
            id = "pl-drive",
            name = "Sunday Drive",
            items = listOf(
                PlaylistItem("i1", "Drive Song 1", "Driver", "ytmusic:track:11111111111", MusicProvider.YOUTUBE_MUSIC, 1L),
                PlaylistItem("i2", "Drive Song 2", "Driver", "ytmusic:track:22222222222", MusicProvider.YOUTUBE_MUSIC, 2L)
            ),
            createdAt = 1L
        )
        val trail = SoundTrail(
            id = "t1",
            name = "Home to Church",
            note = "",
            pinIds = listOf("a", "b"),
            createdAt = 1L,
            legs = listOf(TrailLeg(fromPinId = "a", toPinId = "b", playlistId = "pl-drive"))
        )

        val queue = SoundTrailLogic.buildTrailQueue(trail, listOf(p1, p2), listOf(betweenPlaylist))
        assertEquals(listOf("Song a", "Drive Song 1", "Drive Song 2", "Song b"), queue.map { it.title })
    }

    @Test fun `detectLegDeparture fires separate between-pins playlist when leaving the starting pin`() {
        val p1 = pin("a", 43.6500, -79.3800)
        val p2 = pin("b", 43.6550, -79.3800)
        val betweenPlaylist = Playlist(
            id = "pl-between",
            name = "In Between",
            items = listOf(
                PlaylistItem("i1", "Transit Track", "Band", "ytmusic:track:33333333333", MusicProvider.YOUTUBE_MUSIC, 1L)
            ),
            createdAt = 1L
        )
        val trail = SoundTrail(
            id = "t1",
            name = "Pin A to Pin B",
            note = "",
            pinIds = listOf("a", "b"),
            createdAt = 1L,
            legs = listOf(TrailLeg(fromPinId = "a", toPinId = "b", playlistId = "pl-between"))
        )

        // Still inside Pin A -> no departure trigger
        assertNull(
            SoundTrailLogic.detectLegDeparture(
                previousInsidePinIds = setOf("a"),
                currentInsidePinIds = setOf("a"),
                location = GeoPoint(43.6500, -79.3800),
                trails = listOf(trail),
                pins = listOf(p1, p2),
                playlists = listOf(betweenPlaylist)
            )
        )

        // Left Pin A -> triggers the separate between-pins playlist
        val trigger = SoundTrailLogic.detectLegDeparture(
            previousInsidePinIds = setOf("a"),
            currentInsidePinIds = emptySet(),
            location = GeoPoint(43.6520, -79.3800),
            trails = listOf(trail),
            pins = listOf(p1, p2),
            playlists = listOf(betweenPlaylist)
        )
        assertEquals("pl-between", trigger?.playlist?.id)
        assertEquals("a", trigger?.fromPin?.id)
        assertEquals("b", trigger?.toPin?.id)
        assertEquals(1, trigger?.entries?.size)
    }

    @Test fun `multiple routes leaving Home wait past the fork and switch when heading diverges`() {
        val home = pin("home", 43.6500, -79.3800)
        // Gym is north-west, Church is north-east — both share a northward road out of Home first.
        val gym = pin("gym", 43.6600, -79.3900).copy(place = "Gym")
        val church = pin("church", 43.6620, -79.3700).copy(place = "Church")

        val gymPlaylist = Playlist(
            id = "pl-gym",
            name = "Drive to Gym",
            items = listOf(PlaylistItem("i1", "Pump", "Artist", "ytmusic:track:dQw4w9WgXcQ", MusicProvider.YOUTUBE_MUSIC, 1L)),
            createdAt = 1L
        )
        val churchPlaylist = Playlist(
            id = "pl-church",
            name = "Drive to Church",
            items = listOf(PlaylistItem("i2", "Grace", "Artist", "ytmusic:track:lAwYodrBr2Q", MusicProvider.YOUTUBE_MUSIC, 1L)),
            createdAt = 1L
        )
        val trailGym = SoundTrail("t-gym", "Home to Gym", "", listOf("home", "gym"), 1L,
            listOf(TrailLeg("home", "gym", "pl-gym")))
        val trailChurch = SoundTrail("t-church", "Home to Church", "", listOf("home", "church"), 1L,
            listOf(TrailLeg("home", "church", "pl-church")))

        val candidates = SoundTrailLogic.detectLegDepartureCandidates(
            previousInsidePinIds = setOf("home"),
            currentInsidePinIds = emptySet(),
            trails = listOf(trailGym, trailChurch),
            pins = listOf(home, gym, church),
            playlists = listOf(gymPlaylist, churchPlaylist)
        )
        assertEquals(2, candidates.size)

        // With preferredTrailId set (e.g. from Ask "I'm going to church"), only that trail is returned.
        val preferred = SoundTrailLogic.detectLegDepartureCandidates(
            previousInsidePinIds = setOf("home"),
            currentInsidePinIds = emptySet(),
            trails = listOf(trailGym, trailChurch),
            pins = listOf(home, gym, church),
            playlists = listOf(gymPlaylist, churchPlaylist),
            preferredTrailId = "t-church"
        )
        assertEquals(1, preferred.size)
        assertEquals("t-church", preferred.first().trail.id)

        // Moving straight north on the shared road stays ambiguous.
        val fork = TrailForkState(
            originPoint = GeoPoint(43.6512, -79.3800),
            startedAtMs = 1_000L,
            candidates = candidates
        )
        val sharedRoad = SoundTrailLogic.resolveForkOnMove(
            fork = fork,
            previousPoint = GeoPoint(43.6512, -79.3800),
            currentPoint = GeoPoint(43.6525, -79.3800)
        )
        assertNull("Shared straight road should not prematurely lock a route", sharedRoad)

        // Turning east past the fork toward Church clearly selects the Church leg.
        val pastFork = SoundTrailLogic.resolveForkOnMove(
            fork = fork,
            previousPoint = GeoPoint(43.6525, -79.3800),
            currentPoint = GeoPoint(43.6535, -79.3765)
        )
        assertEquals("t-church", pastFork?.trail?.id)
        assertEquals("pl-church", pastFork?.playlist?.id)

        // Voice / Ask tie-breaker finds the Church trail by destination name.
        val matched = SoundTrailLogic.findTrailForDestination("church", listOf(trailGym, trailChurch), listOf(home, gym, church))
        assertEquals("t-church", matched?.id)
    }

    @Test fun `findLegBetweenPlaces and findLegBetweenPins resolve forward and reverse driving legs`() {
        val home = pin("home", 43.6500, -79.3800).copy(place = "Home")
        val work = pin("work", 43.6700, -79.3900).copy(place = "Work")
        val commutePlaylist = Playlist(
            id = "pl-commute",
            name = "Morning Commute",
            items = listOf(PlaylistItem("i1", "Drive", "Artist", "ytmusic:track:dQw4w9WgXcQ", MusicProvider.YOUTUBE_MUSIC, 1L)),
            createdAt = 1L
        )
        val trail = SoundTrail(
            id = "t-commute",
            name = "Home to Work",
            note = "",
            pinIds = listOf("home", "work"),
            createdAt = 1L,
            legs = listOf(TrailLeg("home", "work", "pl-commute"))
        )

        val forward = SoundTrailLogic.findLegBetweenPlaces(
            fromPlace = "home",
            toPlace = "work",
            trails = listOf(trail),
            pins = listOf(home, work),
            playlists = listOf(commutePlaylist)
        )
        assertEquals("pl-commute", forward?.playlist?.id)
        assertEquals("home", forward?.fromPin?.id)
        assertEquals("work", forward?.toPin?.id)

        // Reverse direction ("Work to Home") still finds the between-pins leg when no separate reverse leg exists.
        val reverse = SoundTrailLogic.findLegBetweenPlaces(
            fromPlace = "work",
            toPlace = "home",
            trails = listOf(trail),
            pins = listOf(home, work),
            playlists = listOf(commutePlaylist)
        )
        assertEquals("pl-commute", reverse?.playlist?.id)
        assertEquals("work", reverse?.fromPin?.id)
        assertEquals("home", reverse?.toPin?.id)

        // Nearest pin lookup detects when the listener is currently standing at Home.
        val atHome = SoundTrailLogic.nearestPinAtLocation(GeoPoint(43.6502, -79.3801), listOf(home, work))
        assertEquals("home", atHome?.id)
        val nowhereNear = SoundTrailLogic.nearestPinAtLocation(GeoPoint(43.6600, -79.3850), listOf(home, work))
        assertNull(nowhereNear)

        val mapTapLeg = SoundTrailLogic.findLegBetweenPins(
            fromPinId = "home",
            toPinId = "work",
            trails = listOf(trail),
            pins = listOf(home, work),
            playlists = listOf(commutePlaylist)
        )
        assertEquals("pl-commute", mapTapLeg?.playlist?.id)
    }
}
