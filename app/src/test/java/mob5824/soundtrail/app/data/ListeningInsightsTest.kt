package mob5824.soundtrail.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.integrations.MusicProvider
import java.time.ZoneOffset
import java.time.ZonedDateTime

class ListeningInsightsTest {

    private fun epoch(year: Int, month: Int, day: Int, hour: Int): Long =
        ZonedDateTime.of(year, month, day, hour, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test fun `build aggregates top places, top artists, time of day, and monthly timeline`() {
        val pins = listOf(
            MusicPin("1", "Midnight Jazz", "Miles Davis", "High Park", "", "u1", MusicProvider.YOUTUBE_MUSIC, GeoPoint(43.64, -79.46), epoch(2026, 11, 5, 9)),
            MusicPin("2", "Chill Lofi Beats", "Nujabes", "high park", "", "u2", MusicProvider.YOUTUBE_MUSIC, GeoPoint(43.64, -79.46), epoch(2026, 11, 10, 23)),
            MusicPin("3", "Acoustic Rain", "Miles Davis", "Harbourfront", "", "u3", MusicProvider.JELLYFIN, GeoPoint(43.63, -79.38), epoch(2026, 10, 14, 19))
        )
        val playlists = listOf(
            Playlist(
                "pl1", "Walks",
                listOf(PlaylistItem("i1", "Kind of Blue", "miles davis", "u1", MusicProvider.YOUTUBE_MUSIC, 0L)),
                0L
            )
        )
        val trails = listOf(SoundTrail("t1", "Park Loop", "", listOf("1", "2"), 1L))
        val plays = listOf(
            LocalPlayEvent("Midnight Jazz", "Miles Davis", MusicProvider.YOUTUBE_MUSIC, epoch(2026, 11, 12, 14))
        )

        val recap = ListeningInsights.build(pins, playlists, trails, plays, ZoneOffset.UTC)

        assertEquals(3, recap.totalPins)
        assertEquals(1, recap.totalPlaylistSongs)
        assertEquals(1, recap.totalTrails)
        assertEquals(1, recap.totalLocalPlays)
        assertEquals(2, recap.uniquePlaces)
        assertEquals(2, recap.uniqueArtists)

        // High Park pinned twice (case-insensitive)
        assertEquals("High Park", recap.topPlaces.first().label)
        assertEquals(2, recap.topPlaces.first().count)

        // Miles Davis appears 4 times total (2 pins + 1 playlist + 1 play)
        assertEquals("Miles Davis", recap.topArtists.first().label)
        assertEquals(4, recap.topArtists.first().count)

        // Mood tags detected locally from titles
        assertTrue(recap.topMoodTags.any { it.label == "Jazz" })

        // Time-of-day buckets: 1 morning (9h), 1 afternoon (14h), 1 evening (19h), 1 late night (23h)
        assertEquals(listOf(1, 1, 1, 1), recap.timeOfDay.map { it.count })

        // Monthly timeline sorted newest first (Nov 2026: 3 events, Oct 2026: 1 event)
        assertEquals("Nov 2026", recap.monthlyTimeline[0].label)
        assertEquals(3, recap.monthlyTimeline[0].count)
        assertEquals("Oct 2026", recap.monthlyTimeline[1].label)
        assertEquals(1, recap.monthlyTimeline[1].count)
    }

    @Test fun `empty library produces clean zeroes without crashing`() {
        val recap = ListeningInsights.build(emptyList(), emptyList(), emptyList(), emptyList(), ZoneOffset.UTC)
        assertEquals(0, recap.totalPins)
        assertTrue(recap.topPlaces.isEmpty())
        assertTrue(recap.topArtists.isEmpty())
        assertTrue(recap.monthlyTimeline.isEmpty())
    }
}
