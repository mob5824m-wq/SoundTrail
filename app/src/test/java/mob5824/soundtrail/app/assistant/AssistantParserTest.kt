package mob5824.soundtrail.app.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.integrations.MusicProvider

/**
 * What a spoken request turns into. This is the part of talking to the app that is testable
 * without a microphone, and the part that decides what a listener's words mean — so it is pinned
 * down in both directions: the sentences that must work, and the phrases that must survive
 * untouched.
 */
class AssistantParserTest {

    @Test
    fun `a plain request is the song`() {
        // Nothing to strip, so the words are searched exactly as they were said.
        assertEquals("bohemian rhapsody", AssistantParser.parse("bohemian rhapsody")?.phrase)
        // A verb in front of a two-word title is a command, and comes off.
        assertEquals("Bohemian Rhapsody", AssistantParser.parse("Play Bohemian Rhapsody")?.phrase)
    }

    @Test
    fun `a one-word title keeps the verb, because the title may be the verb`() {
        // "Play Sunsets" searches for "Play Sunsets": a server search finds the song either way, and a
        // song actually called "Play" is still findable. Matching drops the command word, so the
        // library still answers (see AssistantLibraryTest).
        assertEquals("Play Sunsets", AssistantParser.parse("Play Sunsets")?.phrase)
        assertEquals("Play Play", AssistantParser.parse("Play Play")?.phrase)
    }

    @Test
    fun `command words come off however they were said`() {
        val cases = mapOf(
            "Hey Soundtrail, play Bohemian Rhapsody" to "Bohemian Rhapsody",
            "Sound Trail, play Bohemian Rhapsody" to "Bohemian Rhapsody",
            "Hey Sound Trail, play Bohemian Rhapsody" to "Bohemian Rhapsody",
            "Okay Soundtrail, could you play Bohemian Rhapsody" to "Bohemian Rhapsody",
            "Can you play Bohemian Rhapsody" to "Bohemian Rhapsody",
            "I want to hear Bohemian Rhapsody" to "Bohemian Rhapsody",
            "please play Bohemian Rhapsody" to "Bohemian Rhapsody",
            "find me Bohemian Rhapsody" to "Bohemian Rhapsody",
            "put on Bohemian Rhapsody" to "Bohemian Rhapsody",
            "search for Bohemian Rhapsody" to "Bohemian Rhapsody",
            "queue up Bohemian Rhapsody" to "Bohemian Rhapsody",
            "start playing Bohemian Rhapsody" to "Bohemian Rhapsody"
        )
        // Sorting the keys makes the failure message name the phrase that broke.
        cases.toSortedMap().forEach { (said, expected) ->
            assertEquals(said, expected, AssistantParser.parse(said)?.phrase)
        }
    }

    @Test
    fun `an artist said after the title is kept as the artist`() {
        val request = AssistantParser.parse("Play Sunsets by The xx")
        assertEquals("Sunsets", request?.title)
        assertEquals("The xx", request?.artist)
        // The artist leads the search, because "sunsets" alone finds covers of it.
        assertEquals("The xx Sunsets", request?.phrase)
    }

    @Test
    fun `a title that starts with a command word is not read as two commands`() {
        // What follows the verb begins with a command word of its own, so nothing comes off.
        assertEquals("Play Search and Destroy", AssistantParser.parse("Play Search and Destroy")?.phrase)
        assertEquals("Play Start Me Up", AssistantParser.parse("Play Start Me Up")?.phrase)
        assertEquals("Play Queue the Night", AssistantParser.parse("Play Queue the Night")?.phrase)
    }

    @Test
    fun `the words as said are kept for a title a command word was hiding`() {
        val request = AssistantParser.parse("Play That Funky Music")
        // The command comes off the phrase that is searched first...
        assertEquals("That Funky Music", request?.phrase)
        // ...and the sentence as spoken stays, for a search that finds nothing to try again.
        assertEquals("Play That Funky Music", request?.spoken)
    }

    @Test
    fun `the one place a listener can name is where the look should go`() {
        assertEquals(
            MusicProvider.JELLYFIN,
            AssistantParser.parse("Play Bohemian Rhapsody on Jellyfin")?.provider
        )
        // Where to look is not part of the song.
        assertEquals(
            "Bohemian Rhapsody",
            AssistantParser.parse("Play Bohemian Rhapsody on Jellyfin")?.query
        )
        assertEquals(
            "Bohemian Rhapsody",
            AssistantParser.parse("Play Bohemian Rhapsody on Jellyfin.")?.query
        )
    }

    @Test
    fun `a service this app does not play is not a place to look`() {
        // Spotify and SoundCloud were removed and nothing resolves them any more. The words stay
        // in the query, which costs nothing: the search simply carries them. What must not happen
        // is a row that claims to come from a service this app cannot play.
        listOf("Spotify", "SoundCloud").forEach { named ->
            val request = AssistantParser.parse("Play Bohemian Rhapsody on $named")!!
            assertNull("on $named should name no provider", request.provider)
            assertTrue(
                "on $named should stay in the query",
                request.query.contains(named, ignoreCase = true)
            )
        }
        // YouTube Music was brought back as a real provider, so naming it is a place to look and
        // the words come off the query instead of being searched for.
        listOf("YouTube Music", "YouTube", "YT Music").forEach { named ->
            val request = AssistantParser.parse("Play Bohemian Rhapsody on $named")!!
            assertEquals(
                "on $named should name YouTube Music",
                MusicProvider.YOUTUBE_MUSIC,
                request.provider
            )
            assertEquals("on $named is not part of the song", "Bohemian Rhapsody", request.query)
        }
    }

    @Test
    fun `a description of a feeling goes to the mood reader`() {
        assertTrue(AssistantParser.parse("I feel like something calm")?.mood == true)
        assertTrue(AssistantParser.parse("something chill for the drive")?.mood == true)
        assertTrue(AssistantParser.parse("put me in the mood for a party")?.mood == true)
        assertTrue(AssistantParser.parse("make me a mix for cooking")?.mood == true)
    }

    @Test
    fun `a song by an artist is a song, however it feels`() {
        // "Vibes" is a title here, and "by" is what says so.
        assertEquals("Kygo", AssistantParser.parse("play Vibes by Kygo")?.artist)
        assertFalse(AssistantParser.parse("play Vibes by Kygo")?.mood == true)
    }

    @Test
    fun `dictation punctuation is cleaned rather than searched for`() {
        // A recogniser's full stop, exclamation or pause is not part of the song.
        assertEquals("Play Sunsets", AssistantParser.parse("Play Sunsets.")?.phrase)
        assertEquals("Bohemian Rhapsody", AssistantParser.parse("Play Bohemian Rhapsody!")?.phrase)
        assertEquals("The xx", AssistantParser.parse("play Sunsets by The xx!")?.artist)
        assertEquals("Bohemian Rhapsody", AssistantParser.parse("Okay Soundtrail, play Bohemian Rhapsody")?.phrase)
    }

    @Test
    fun `silence and bare commands ask for a request instead of searching`() {
        assertNull(AssistantParser.parse(""))
        assertNull(AssistantParser.parse("   "))
        assertNull(AssistantParser.parse("Play"))
        assertNull(AssistantParser.parse("Hey Soundtrail"))
        assertNull(AssistantParser.parse("please play"))
    }

    @Test
    fun `the song word is dropped when it is only a label`() {
        // "the song X" is how people say it, so the label comes off...
        assertEquals("Sunsets", AssistantParser.parse("Play the song Sunsets")?.phrase)
        assertEquals("Sunsets", AssistantParser.parse("Play the track Sunsets")?.phrase)
        // ...and a bare "song" only when a title still has two words to stand on, so "Song 2"
        // keeps its name.
        assertEquals("Bohemian Rhapsody", AssistantParser.parse("Play song Bohemian Rhapsody")?.phrase)
        assertEquals("Song 2", AssistantParser.parse("Play Song 2")?.phrase)
        assertEquals("Song 2", AssistantParser.parse("Play Song 2 by Blur")?.title)
    }

    // ----- "find music on Jellyfin that fits …": the request the Mood tab builds -----

    @Test
    fun `a find-my-music request names the place and the feeling`() {
        val said = AssistantParser.findMusic("find music on Jellyfin that fits: tired but warm")!!
        assertEquals("tired but warm", said.text)
        assertEquals(MusicProvider.JELLYFIN, said.provider)
        // The same sentence without the colon, and the way a person would say it out loud.
        assertEquals(
            "rainy sunday",
            AssistantParser.findMusic("find me music on Jellyfin that fits rainy sunday")?.text
        )
        assertEquals(
            MusicProvider.JELLYFIN,
            AssistantParser.findMusic("find me music on Jellyfin that fits rainy sunday")?.provider
        )
        val walked = AssistantParser.findMusic("find music on Jellyfin which suits a long walk")!!
        assertEquals(MusicProvider.JELLYFIN, walked.provider)
        assertEquals("a long walk", walked.text)
        assertEquals(
            MusicProvider.JELLYFIN,
            AssistantParser.findMusic("find music on Jellyfin that matches quiet focus")?.provider
        )
    }

    @Test
    fun `a find-my-music request naming an unplayable service is not claimed as a mood`() {
        // With no joiner this reader can see and no place it recognises, the sentence is left to
        // the ordinary parser rather than being turned into a mood reading about "on Spotify".
        assertNull(AssistantParser.findMusic("find music on Spotify that fits: tired but warm"))
        // YouTube Music is a place this app can look, so the same sentence is a mood reading
        // there and the feeling survives without the service in it.
        val onYouTube =
            AssistantParser.findMusic("find music on YouTube Music that fits driving at night")!!
        assertEquals("driving at night", onYouTube.text)
        assertEquals(MusicProvider.YOUTUBE_MUSIC, onYouTube.provider)
        // A feeling is still a feeling without any place named at all.
        assertEquals(
            "tired but warm",
            AssistantParser.findMusic("find music that fits: tired but warm")?.text
        )
    }

    @Test
    fun `the service is optional, and the joiner comes off either way`() {
        val plain = AssistantParser.findMusic("find music that fits: homesick")!!
        assertEquals("homesick", plain.text)
        assertNull(plain.provider)
        // "goes with", "to suit", and a plain "for" are the same request in different words.
        assertEquals("a slow morning", AssistantParser.findMusic("find music that goes with a slow morning")?.text)
        assertEquals("a slow morning", AssistantParser.findMusic("find music for a slow morning")?.text)
        assertEquals("a rainy day", AssistantParser.findMusic("find music on Jellyfin for a rainy day")?.text)
        assertEquals("a rainy day", AssistantParser.findMusic("find music to suit a rainy day")?.text)
    }

    @Test
    fun `a find request that is really a song stays a song request`() {
        // "find music by the xx" names an artist: it is a search, not a mood, and the ordinary
        // parser has to get it — this reader must not claim it first.
        assertNull(AssistantParser.findMusic("find music by the xx"))
        assertNull(AssistantParser.findMusic("find music"))
        assertNull(AssistantParser.findMusic("play sunsets"))
        // A feeling with no lead-in is left alone too: that is the mood cue path's job.
        assertNull(AssistantParser.findMusic("i feel like something calm"))
        // And a naming one is still read as a search, unchanged.
        assertEquals("the xx sunsets", AssistantParser.parse("play the xx sunsets")?.phrase?.lowercase())
    }

    // ----- "I'm going from A to B": between-pins route requests -----

    @Test
    fun `from-to route phrasing extracts both origin and destination cleanly`() {
        val cases = mapOf(
            "I'm going from Home to Work" to RouteRequest("Home", "Work"),
            "Sound Trail, I'm going from Home to Church" to RouteRequest("Home", "Church"),
            "driving from the gym to the office please" to RouteRequest("gym", "office"),
            "heading from Coffee Shop to Sunset Overlook now" to RouteRequest("Coffee Shop", "Sunset Overlook"),
            "play music for the drive from Home to Work" to RouteRequest("Home", "Work"),
            "from Home to Work" to RouteRequest("Home", "Work")
        )
        cases.forEach { (said, expected) ->
            assertEquals(said, expected, AssistantParser.route(said))
        }
    }

    @Test
    fun `single destinations and song titles are not mistaken for from-to routes`() {
        assertNull(AssistantParser.route("I'm going to Work"))
        assertNull(AssistantParser.route("Play From Eden by Hozier"))
        assertNull(AssistantParser.route("I'm going from Home to Home"))
        assertNull(AssistantParser.route("find music that fits a drive from home to work"))
    }

    // ----- "I'm on my way to …": destination playlist requests -----

    @Test
    fun `on-my-way phrasing extracts the destination cleanly`() {
        val cases = mapOf(
            "I'm on my way to the gym" to "gym",
            "on my way to work" to "work",
            "I'm going to Sunset Overlook" to "Sunset Overlook",
            "Sound Trail, I'm going to Sunset Overlook" to "Sunset Overlook",
            "SoundTrail, I'm on my way to work" to "work",
            "im going to Midnight City" to "Midnight City",
            "we're going to Central Park" to "Central Park",
            "I'm going home" to "home",
            "on my way home" to "home",
            "heading home" to "home",
            "Hey Soundtrail, I am heading to Central Park now" to "Central Park",
            "headed over to grandma's house" to "grandma's house",
            "driving to the office please" to "office",
            "walking to the coffee shop" to "coffee shop",
            "leaving for the airport" to "airport",
            "play my playlist for the beach" to "beach",
            "put on my gym playlist" to "gym"
        )
        cases.forEach { (said, expected) ->
            assertEquals(said, expected, AssistantParser.destination(said))
        }
    }

    @Test
    fun `song titles and mood requests are not mistaken for destinations`() {
        assertNull(AssistantParser.destination("Play On My Way by Alan Walker"))
        assertNull(AssistantParser.destination("Play Going to California"))
        assertNull(AssistantParser.destination("Going Home"))
        assertNull(AssistantParser.destination("Play Sunsets by The xx"))
        assertNull(AssistantParser.destination("Something calm for a long drive"))
        assertNull(AssistantParser.destination("find music on Jellyfin that fits driving at night"))
        assertNull(AssistantParser.destination("I feel like something upbeat"))
        assertNull(AssistantParser.destination("Play"))
    }

    // ----- "play a … community playlist": community playlist voice/text requests -----

    @Test
    fun `community playlist requests extract the topic cleanly`() {
        val cases = mapOf(
            "play a chill lofi community playlist" to "chill lofi",
            "Sound Trail, play a chill lofi community playlist" to "chill lofi",
            "Hey Soundtrail, find me a community playlist for studying" to "studying",
            "put on a 90s hip hop community playlist on YouTube Music" to "90s hip hop",
            "search community playlists for late night drive" to "late night drive",
            "community playlist: rainy coffee shop" to "rainy coffee shop"
        )
        cases.forEach { (said, expected) ->
            assertEquals(said, expected, AssistantParser.communityPlaylist(said))
        }
    }

    @Test
    fun `non-community or jellyfin playlist requests are not claimed as youtube community playlists`() {
        assertNull(AssistantParser.communityPlaylist("play my gym playlist"))
        assertNull(AssistantParser.communityPlaylist("I'm on my way to the community center"))
        assertNull(AssistantParser.communityPlaylist("play a chill community playlist on Jellyfin"))
        assertNull(AssistantParser.communityPlaylist("play a community playlist"))
    }

}
