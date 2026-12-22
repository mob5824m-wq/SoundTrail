package mob5824.soundtrail.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePresetTest {

    @Test fun `exactly three local voice options exist and unknown keys default to warm`() {
        assertEquals(3, VoicePreset.entries.size)
        assertEquals(VoicePreset.WARM, VoicePreset.fromKey(null))
        assertEquals(VoicePreset.WARM, VoicePreset.fromKey(""))
        assertEquals(VoicePreset.WARM, VoicePreset.fromKey("unknown"))
        assertEquals(VoicePreset.WARM, VoicePreset.fromKey("warm"))
        assertEquals(VoicePreset.BRIGHT, VoicePreset.fromKey("BRIGHT"))
        assertEquals(VoicePreset.CALM, VoicePreset.fromKey(" calm "))
    }

    @Test fun `network voices and uninstalled voices are never selected`() {
        val candidates = listOf(
            LocalVoiceCandidate(
                name = "en-us-x-sfg-network",
                language = "en",
                country = "US",
                quality = 500,
                latency = 100,
                networkRequired = true
            ),
            LocalVoiceCandidate(
                name = "en-us-x-tpf-uninstalled",
                language = "en",
                country = "US",
                quality = 500,
                latency = 100,
                networkRequired = false,
                notInstalled = true
            ),
            LocalVoiceCandidate(
                name = "en-us-x-tpd-local",
                language = "en",
                country = "US",
                quality = 400,
                latency = 200,
                networkRequired = false
            )
        )

        val ranked = VoiceSelectionPolicy.rankLocalVoices(candidates, "en", "US")
        assertEquals(listOf("en-us-x-tpd-local"), ranked.map { it.name })
    }

    @Test fun `local voices rank exact country match and higher quality first`() {
        val candidates = listOf(
            LocalVoiceCandidate("en-gb-x-rjs-local", "en", "GB", quality = 500, latency = 100, networkRequired = false),
            LocalVoiceCandidate("en-us-x-low-local", "en", "US", quality = 200, latency = 100, networkRequired = false),
            LocalVoiceCandidate("en-us-x-neural-local", "en", "US", quality = 400, latency = 200, networkRequired = false),
            LocalVoiceCandidate("en-us-x-plain", "en", "US", quality = 400, latency = 200, networkRequired = false),
            LocalVoiceCandidate("fr-fr-x-fra-local", "fr", "FR", quality = 500, latency = 100, networkRequired = false)
        )

        val ranked = VoiceSelectionPolicy.rankLocalVoices(candidates, "en", "US")
        assertEquals(
            listOf(
                "en-us-x-neural-local",
                "en-us-x-plain",
                "en-us-x-low-local",
                "en-gb-x-rjs-local"
            ),
            ranked.map { it.name }
        )
    }

    @Test fun `three presets map to three distinct installed local voices when available`() {
        val candidates = listOf(
            LocalVoiceCandidate("en-us-x-iom-local", "en", "US", quality = 500, latency = 150, networkRequired = false),
            LocalVoiceCandidate("en-us-x-tpf-local", "en", "US", quality = 450, latency = 150, networkRequired = false),
            LocalVoiceCandidate("en-us-x-tpd-local", "en", "US", quality = 400, latency = 150, networkRequired = false)
        )

        val warm = VoiceSelectionPolicy.select(VoicePreset.WARM, candidates, "en", "US")
        val bright = VoiceSelectionPolicy.select(VoicePreset.BRIGHT, candidates, "en", "US")
        val calm = VoiceSelectionPolicy.select(VoicePreset.CALM, candidates, "en", "US")

        assertEquals("en-us-x-iom-local", warm.voiceName)
        assertEquals("en-us-x-tpf-local", bright.voiceName)
        assertEquals("en-us-x-tpd-local", calm.voiceName)
        assertTrue(warm.usesDistinctVoice)
        assertTrue(bright.usesDistinctVoice)
        assertTrue(calm.usesDistinctVoice)
    }

    @Test fun `fewer than three local voices fall back to best local voice with distinct tuning`() {
        val single = listOf(
            LocalVoiceCandidate("en-us-x-only-local", "en", "US", quality = 400, latency = 200, networkRequired = false)
        )

        val warm = VoiceSelectionPolicy.select(VoicePreset.WARM, single, "en", "US")
        val bright = VoiceSelectionPolicy.select(VoicePreset.BRIGHT, single, "en", "US")
        val calm = VoiceSelectionPolicy.select(VoicePreset.CALM, single, "en", "US")

        assertEquals("en-us-x-only-local", warm.voiceName)
        assertEquals("en-us-x-only-local", bright.voiceName)
        assertEquals("en-us-x-only-local", calm.voiceName)
        assertFalse(bright.usesDistinctVoice)
        assertFalse(calm.usesDistinctVoice)
        assertNotEquals(warm.pitch, bright.pitch)
        assertNotEquals(warm.pitch, calm.pitch)
        assertNotEquals(bright.pitch, calm.pitch)
    }

    @Test fun `no local voices leaves voiceName null while keeping preset tuning`() {
        val networkOnly = listOf(
            LocalVoiceCandidate("en-us-x-net", "en", "US", quality = 500, latency = 100, networkRequired = true)
        )
        val selection = VoiceSelectionPolicy.select(VoicePreset.CALM, networkOnly, "en", "US")
        assertNull(selection.voiceName)
        assertEquals(VoicePreset.CALM.fallbackPitch, selection.pitch)
        assertEquals(VoicePreset.CALM.fallbackSpeechRate, selection.speechRate)
    }

    @Test fun `prepareSpokenText smooths SoundTrail pronunciation and UI punctuation`() {
        assertEquals(
            "Hi from Sound Trail, ready to play, next up.",
            VoiceSelectionPolicy.prepareSpokenText("  Hi from SoundTrail · ready to play — next up.  ")
        )
        assertEquals("", VoiceSelectionPolicy.prepareSpokenText("   "))
    }
}
