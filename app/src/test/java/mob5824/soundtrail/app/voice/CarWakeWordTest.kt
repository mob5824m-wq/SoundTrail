package mob5824.soundtrail.app.voice

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.MainSources
import mob5824.soundtrail.app.data.AppSettingsPolicy
import mob5824.soundtrail.app.playback.RepeatMode

class CarWakeWordTest {

    @Test fun `one-breath requests wake on both Sound Trail and SoundTrail`() {
        val cases = mapOf(
            "Sound Trail, play Bohemian Rhapsody" to "play Bohemian Rhapsody",
            "SoundTrail play Midnight City" to "play Midnight City",
            "Hey Sound Trail, I'm going to Sunset Overlook" to "I'm going to Sunset Overlook",
            "Okay SoundTrail, play a chill lofi community playlist" to "play a chill lofi community playlist",
            "sound-trail next song" to "next song",
            "radio chatter in the background hey sound trail pause the music" to "pause the music"
        )
        cases.forEach { (spoken, expectedCommand) ->
            assertTrue(spoken, CarWakeWordPolicy.containsWakeWord(spoken))
            assertEquals(
                spoken,
                WakeWordMatch.Command(expectedCommand),
                CarWakeWordPolicy.evaluateUtterance(spoken, armed = false)
            )
        }
    }

    @Test fun `saying bare Sound Trail or SoundTrail arms the follow-up command window`() {
        assertEquals(WakeWordMatch.WakeOnly, CarWakeWordPolicy.evaluateUtterance("Sound Trail", armed = false))
        assertEquals(WakeWordMatch.WakeOnly, CarWakeWordPolicy.evaluateUtterance("Hey SoundTrail!", armed = false))

        // Once armed, the next phrase executes directly without repeating the wake word.
        assertEquals(
            WakeWordMatch.Command("I'm on my way to the gym"),
            CarWakeWordPolicy.evaluateUtterance("I'm on my way to the gym", armed = true)
        )
        assertEquals(
            WakeWordMatch.Cancelled,
            CarWakeWordPolicy.evaluateUtterance("never mind", armed = true)
        )
    }

    @Test fun `playlists named Sound Trail survive while repeated wake-word false starts come off`() {
        assertEquals(
            WakeWordMatch.Command("play my Sound Trail playlist"),
            CarWakeWordPolicy.evaluateUtterance("Sound Trail, play my Sound Trail playlist", armed = false)
        )
        assertEquals(
            WakeWordMatch.Command("play Sunsets"),
            CarWakeWordPolicy.evaluateUtterance("Sound Trail, uh, hey SoundTrail, play Sunsets", armed = false)
        )
    }

    @Test fun `ambient speech without the wake word is ignored while in standby`() {
        assertFalse(CarWakeWordPolicy.containsWakeWord("turn left at the next traffic light"))
        assertEquals(
            WakeWordMatch.Ignored,
            CarWakeWordPolicy.evaluateUtterance("turn left at the next traffic light", armed = false)
        )
        assertEquals(
            WakeWordMatch.Ignored,
            CarWakeWordPolicy.evaluateUtterance("   ", armed = true)
        )
    }

    @Test fun `in-car transport and quick-pin phrases map to player controls without hijacking song searches`() {
        assertEquals(CarVoiceCommand.Pause, CarWakeWordPolicy.parseControlCommand("pause the music"))
        assertEquals(CarVoiceCommand.Resume, CarWakeWordPolicy.parseControlCommand("resume"))
        assertEquals(CarVoiceCommand.Stop, CarWakeWordPolicy.parseControlCommand("stop playing"))
        assertEquals(CarVoiceCommand.Next, CarWakeWordPolicy.parseControlCommand("next song please"))
        assertEquals(CarVoiceCommand.Previous, CarWakeWordPolicy.parseControlCommand("previous track"))
        assertEquals(CarVoiceCommand.SetShuffle(true), CarWakeWordPolicy.parseControlCommand("turn on shuffle"))
        assertEquals(CarVoiceCommand.SetShuffle(false), CarWakeWordPolicy.parseControlCommand("shuffle off"))
        assertEquals(CarVoiceCommand.SetRepeat(RepeatMode.ONE), CarWakeWordPolicy.parseControlCommand("repeat this song"))
        assertEquals(CarVoiceCommand.SetRepeat(RepeatMode.ALL), CarWakeWordPolicy.parseControlCommand("repeat all"))
        assertEquals(CarVoiceCommand.SetRepeat(RepeatMode.OFF), CarWakeWordPolicy.parseControlCommand("turn off repeat"))
        assertEquals(CarVoiceCommand.WhatsPlaying, CarWakeWordPolicy.parseControlCommand("what song is this"))
        assertEquals(CarVoiceCommand.PinCurrentSong, CarWakeWordPolicy.parseControlCommand("pin this song"))
        assertEquals(CarVoiceCommand.StopListening, CarWakeWordPolicy.parseControlCommand("turn off car play"))

        // Song, mood, and destination requests fall through to the assistant pipeline.
        assertNull(CarWakeWordPolicy.parseControlCommand("play Midnight City"))
        assertNull(CarWakeWordPolicy.parseControlCommand("play Pause by Pitbull"))
        assertNull(CarWakeWordPolicy.parseControlCommand("I'm going to Central Park"))
    }

    @Test fun `recognizer backoff stops on missing permission and backs off on busy or network errors`() {
        assertNull(CarWakeWordPolicy.restartDelayMs(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, 1))
        assertEquals(250L, CarWakeWordPolicy.restartDelayMs(SpeechRecognizer.ERROR_NO_MATCH, 0))
        assertEquals(250L, CarWakeWordPolicy.restartDelayMs(SpeechRecognizer.ERROR_SPEECH_TIMEOUT, 3))
        val busy1 = CarWakeWordPolicy.restartDelayMs(SpeechRecognizer.ERROR_RECOGNIZER_BUSY, 1)!!
        val busy2 = CarWakeWordPolicy.restartDelayMs(SpeechRecognizer.ERROR_RECOGNIZER_BUSY, 2)!!
        assertTrue("busy errors should back off exponentially", busy2 > busy1)
    }

    @Test fun `car wake-word listening is strictly opt-in and declared as an unexported microphone foreground service`() {
        assertFalse(
            "auto-start with Android Auto must default to off until the listener opts in",
            AppSettingsPolicy.DEFAULT_CAR_AUTO_START_WAKE_WORD
        )
        val manifest = MainSources.mainDir().resolve("AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE_MICROPHONE"))
        assertTrue(manifest.contains("android:name=\".voice.CarWakeWordService\""))
        assertTrue(manifest.contains("android:foregroundServiceType=\"microphone\""))
    }
}
