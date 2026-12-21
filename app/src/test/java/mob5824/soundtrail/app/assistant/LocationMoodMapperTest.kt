package mob5824.soundtrail.app.assistant

import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.integrations.YouTubeMusicCollection
import mob5824.soundtrail.app.taste.TasteAnswers
import mob5824.soundtrail.app.taste.TasteQuiz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationMoodMapperTest {

    @Test fun `going to church and common typos resolve to worship music`() {
        val exact = LocationMoodMapper.forDestination("church")
        assertNotNull(exact)
        assertEquals("worship music", exact!!.moodLabel)
        assertEquals("worship music", exact.playlistQuery)

        val typo = LocationMoodMapper.forDestination("cherch")
        assertNotNull(typo)
        assertEquals("worship music", typo!!.moodLabel)

        val chapel = LocationMoodMapper.forDestination("Grace Chapel")
        assertNotNull(chapel)
        assertEquals("worship music", chapel!!.moodLabel)

        val service = LocationMoodMapper.forDestination("sunday service")
        assertNotNull(service)
        assertEquals("worship music", service!!.moodLabel)
    }

    @Test fun `common destinations map to appropriate community playlist moods`() {
        assertEquals("workout music", LocationMoodMapper.forDestination("the gym")?.moodLabel)
        assertEquals("focus music", LocationMoodMapper.forDestination("library")?.moodLabel)
        assertEquals("coffeehouse music", LocationMoodMapper.forDestination("coffee shop")?.moodLabel)
        assertEquals("chill outdoor music", LocationMoodMapper.forDestination("the beach")?.moodLabel)
        assertEquals("calming music", LocationMoodMapper.forDestination("dentist")?.moodLabel)
        assertEquals("party music", LocationMoodMapper.forDestination("house party")?.moodLabel)
    }

    @Test fun `unknown or blank destinations return null`() {
        assertNull(LocationMoodMapper.forDestination(""))
        assertNull(LocationMoodMapper.forDestination("   "))
        assertNull(LocationMoodMapper.forDestination("Zorgblax Plaza"))
    }

    @Test fun `taste ranker gently promotes community playlists matching the listener's saved taste`() {
        val taste = TasteQuiz.profile(
            TasteAnswers(
                picked = mapOf("genres" to setOf("gospel", "acoustic")),
                artists = listOf("Maverick City Music")
            )
        )
        val playlists = listOf(
            YouTubeMusicCollection("VL1", "Sunday Worship Hits", "Curator A"),
            YouTubeMusicCollection("VL2", "Acoustic Worship by Maverick City Music", "Maverick City Music"),
            YouTubeMusicCollection("VL3", "Random Mix", "Curator C")
        )
        val ranked = TasteAskRanker.rankCommunityPlaylists(playlists, taste)
        assertEquals("VL2", ranked.first().browseId)
    }

    @Test fun `taste ranker leaves order unchanged when taste profile is null or empty`() {
        val hits = listOf(
            AssistantHit("Song A", "Artist 1", MusicProvider.YOUTUBE_MUSIC, "YouTube Music", url = "ytmusic:track:aaaaaaaaaaa"),
            AssistantHit("Song B", "Artist 2", MusicProvider.YOUTUBE_MUSIC, "YouTube Music", url = "ytmusic:track:bbbbbbbbbbb")
        )
        assertEquals(hits, TasteAskRanker.rankHits(hits, null))
        assertEquals(hits, TasteAskRanker.rankHits(hits, TasteQuiz.profile(TasteAnswers())))
    }

    @Test fun `taste ranker promotes Ask song hits by favorite artists from the taste quiz`() {
        val taste = TasteQuiz.profile(TasteAnswers(artists = listOf("Maverick City Music")))
        val hits = listOf(
            AssistantHit("Jireh (Cover)", "Studio Band", MusicProvider.YOUTUBE_MUSIC, "YouTube Music", url = "ytmusic:track:aaaaaaaaaaa"),
            AssistantHit("Jireh", "Maverick City Music", MusicProvider.YOUTUBE_MUSIC, "YouTube Music", url = "ytmusic:track:bbbbbbbbbbb")
        )
        val ranked = TasteAskRanker.rankHits(hits, taste)
        assertTrue(ranked.first().artist.contains("Maverick City Music"))
    }
}
