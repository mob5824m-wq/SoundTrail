package mob5824.soundtrail.app.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.automation.AutomationRule
import mob5824.soundtrail.app.data.BackupFormat
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.data.Playlist
import mob5824.soundtrail.app.data.PlaylistItem
import mob5824.soundtrail.app.data.SoundTrail
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.sync.SyncPayloads

class PlacePlaylistMatcherTest {

    private fun song(id: String, title: String, playable: Boolean = true) = PlaylistItem(
        id = id,
        title = title,
        artist = "Artist",
        url = if (playable) "ytmusic:track:${id.padEnd(11, 'a').take(11)}" else null,
        provider = if (playable) MusicProvider.YOUTUBE_MUSIC else null,
        createdAt = 1L
    )

    private fun pin(id: String, title: String, place: String) = MusicPin(
        id = id,
        title = title,
        artist = "Artist",
        place = place,
        note = "",
        url = "ytmusic:track:${id.padEnd(11, 'b').take(11)}",
        provider = MusicProvider.YOUTUBE_MUSIC,
        point = GeoPoint(43.45, -80.49),
        createdAt = 1L
    )

    @Test fun `explicit playlist place takes priority over playlist name and pins`() {
        val gymList = Playlist("p1", "Beast Mode", listOf(song("s1", "Power"), song("s2", "Run")), 1L, place = "Gym")
        val namedList = Playlist("p2", "Gym Cool Down", listOf(song("s3", "Slow")), 2L)
        val gymPin = pin("pin1", "Pinned Track", "Gym")

        val match = PlacePlaylistMatcher.match(
            destination = "gym",
            playlists = listOf(namedList, gymList),
            automations = emptyList(),
            pins = listOf(gymPin)
        )

        assertNotNull(match)
        assertEquals("Beast Mode", match!!.sourceLabel)
        assertTrue(match.isPlaylist)
        assertEquals(listOf("Power", "Run"), match.hits.map { it.title })
        assertEquals("On your way to Gym — playing Beast Mode (2 songs).", PlacePlaylistMatcher.replySentence("gym", match))
    }

    @Test fun `an automation rule named after a place resolves its target playlist`() {
        val focusList = Playlist("p1", "Deep Focus", listOf(song("s1", "Ambient 1")), 1L)
        val rule = AutomationRule(id = "r1", name = "Work", playlistId = "p1")

        val match = PlacePlaylistMatcher.match(
            destination = "work",
            playlists = listOf(focusList),
            automations = listOf(rule),
            pins = emptyList()
        )

        assertNotNull(match)
        assertEquals("Deep Focus", match!!.sourceLabel)
        assertEquals("Work", match.destination)
        assertEquals(1, match.hits.size)
    }

    @Test fun `a playlist named after the place matches even without a place tag`() {
        val beachList = Playlist("p1", "Beach Day", listOf(song("s1", "Waves")), 1L)

        val match = PlacePlaylistMatcher.match(
            destination = "beach",
            playlists = listOf(beachList),
            automations = emptyList(),
            pins = emptyList()
        )

        assertNotNull(match)
        assertEquals("Beach Day", match!!.sourceLabel)
        assertTrue(match.isPlaylist)
    }

    @Test fun `a sound trail or saved pins at the destination play when no playlist matches`() {
        val p1 = pin("pin1", "Track 1", "Central Park")
        val p2 = pin("pin2", "Track 2", "Central Park")
        val trail = SoundTrail("t1", "River Walk", "", listOf("pin1", "pin2"), 1L)

        val trailMatch = PlacePlaylistMatcher.match(
            destination = "river walk",
            playlists = emptyList(),
            automations = emptyList(),
            pins = listOf(p1, p2),
            trails = listOf(trail)
        )
        assertNotNull(trailMatch)
        assertEquals("River Walk", trailMatch!!.sourceLabel)
        assertFalse(trailMatch.isPlaylist)
        assertEquals(2, trailMatch.hits.size)

        val pinMatch = PlacePlaylistMatcher.match(
            destination = "Central Park",
            playlists = emptyList(),
            automations = emptyList(),
            pins = listOf(p1, p2)
        )
        assertNotNull(pinMatch)
        assertEquals("Central Park", pinMatch!!.sourceLabel)
        assertEquals(2, pinMatch.hits.size)
    }

    @Test fun `saying you are going somewhere matches pin names when no playlist or pin place matches`() {
        val overlookPin = pin("pin1", "Sunset Overlook", "Somewhere special")
        val cafePin = pin("pin2", "Blue Bottle Cafe", "142 King St")

        val dest1 = AssistantParser.destination("I'm going to Sunset Overlook")!!
        val match1 = PlacePlaylistMatcher.match(
            destination = dest1,
            playlists = emptyList(),
            automations = emptyList(),
            pins = listOf(overlookPin, cafePin)
        )
        assertNotNull(match1)
        assertEquals("Sunset Overlook", match1!!.destination)
        assertEquals("Sunset Overlook", match1.sourceLabel)
        assertEquals(listOf("pin1"), match1.hits.map { it.itemId })
        assertEquals(
            "On your way to Sunset Overlook — playing 1 song from Sunset Overlook.",
            PlacePlaylistMatcher.replySentence(dest1, match1)
        )

        val dest2 = AssistantParser.destination("im going to Blue Bottle")!!
        val match2 = PlacePlaylistMatcher.match(
            destination = dest2,
            playlists = emptyList(),
            automations = emptyList(),
            pins = listOf(overlookPin, cafePin)
        )
        assertNotNull(match2)
        assertEquals("Blue Bottle Cafe", match2!!.destination)
        assertEquals("142 King St", match2.sourceLabel)
        assertEquals(listOf("pin2"), match2.hits.map { it.itemId })
        assertEquals(
            "On your way to Blue Bottle Cafe — playing 1 song from 142 King St.",
            PlacePlaylistMatcher.replySentence(dest2, match2)
        )
    }

    @Test fun `exact pin name matches join pins saved at that place without duplicating pins`() {
        val byPlace = pin("pin1", "Ocean Eyes", "Beach")
        val byName = pin("pin2", "Beach", "Somewhere special")
        val byBoth = pin("pin3", "Beach", "Beach")
        val partialTitleElsewhere = pin("pin4", "Beach Boys Medley", "High School")

        val match = PlacePlaylistMatcher.match(
            destination = "beach",
            playlists = emptyList(),
            automations = emptyList(),
            pins = listOf(byName, byPlace, byBoth, partialTitleElsewhere)
        )

        assertNotNull(match)
        assertEquals("Beach", match!!.destination)
        assertEquals("Beach", match.sourceLabel)
        assertEquals(listOf("pin1", "pin3", "pin2"), match.hits.map { it.itemId })
    }

    @Test fun `inner word substrings and default somewhere special places never trigger false pin matches`() {
        val pins = listOf(
            pin("p1", "Fireworks", "Somewhere special"),
            pin("p2", "Gymnopedie", "Somewhere special"),
            pin("p3", "Us", "Somewhere special")
        )

        assertNull(PlacePlaylistMatcher.match("work", emptyList(), emptyList(), pins))
        assertNull(PlacePlaylistMatcher.match("gym", emptyList(), emptyList(), pins))
        assertNull(PlacePlaylistMatcher.match("campus", emptyList(), emptyList(), pins))
        assertNull(PlacePlaylistMatcher.match("special", emptyList(), emptyList(), pins))
    }

    @Test fun `empty playlists and unmatched destinations give honest replies`() {
        val emptyGym = Playlist("p1", "Pump Up", emptyList(), 1L, place = "Gym")
        val emptyMatch = PlacePlaylistMatcher.match("gym", listOf(emptyGym), emptyList(), emptyList())
        assertTrue(PlacePlaylistMatcher.replySentence("gym", emptyMatch).contains("no playable songs"))

        val missing = PlacePlaylistMatcher.match("mars", listOf(emptyGym), emptyList(), emptyList())
        assertNull(missing)
        assertTrue(PlacePlaylistMatcher.replySentence("mars", null).contains("No playlist or pins found"))
    }

    @Test fun `quickDestinations deduplicates places across playlists, automations, and pins`() {
        val lists = listOf(Playlist("p1", "Beast Mode", emptyList(), 1L, place = "Gym"))
        val rules = listOf(
            AutomationRule("r1", "gym", "p1"),
            AutomationRule("r2", "Work", "p1")
        )
        val pins = listOf(
            pin("pin1", "Song", "Coffee Shop"),
            pin("pin2", "Song 2", "Somewhere special")
        )

        assertEquals(
            listOf("Gym", "Work", "Coffee Shop"),
            PlacePlaylistMatcher.quickDestinations(lists, rules, pins)
        )
    }

    @Test fun `playlist place survives backup export and cloud sync snapshot round-trips`() {
        val playlist = Playlist("p1", "Morning Lift", listOf(song("s1", "Rise")), 10L, place = "Gym")

        val backupJson = BackupFormat.export(emptyList(), listOf(playlist), emptyList())
        val parsed = BackupFormat.parse(backupJson)
        assertEquals("Gym", parsed.playlists.single().place)

        val records = SyncPayloads.snapshot(emptyList(), listOf(playlist), emptyList())
            .associateBy { "${it.kind}:${it.entityId}" }
        val restored = SyncPayloads.restore(records, emptyList()) { false }
        assertEquals("Gym", restored.playlists.single().place)
    }
}
