package mob5824.soundtrail.app.integrations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LyricsTest {

    @Test fun `parseLrc handles multi-timestamp lines, offset headers and activeLineIndex binary search`() {
        val lrc = """
            [ar:M83]
            [ti:Midnight City]
            [offset:+500]
            [00:10.00]Waiting in a car
            [00:14.25][00:44.25]Waiting for a ride in the dark
            [00:22.100]The night city grows
        """.trimIndent()

        val lines = LyricsParser.parseLrc(lrc)
        assertEquals(4, lines.size)
        assertEquals(10_500L, lines[0].timeMs)
        assertEquals("Waiting in a car", lines[0].text)
        assertEquals(14_750L, lines[1].timeMs)
        assertEquals("Waiting for a ride in the dark", lines[1].text)
        assertEquals(22_600L, lines[2].timeMs)
        assertEquals("The night city grows", lines[2].text)
        assertEquals(44_750L, lines[3].timeMs)
        assertEquals("Waiting for a ride in the dark", lines[3].text)

        assertEquals(-1, LyricsParser.activeLineIndex(lines, 5_000L))
        assertEquals(0, LyricsParser.activeLineIndex(lines, 10_500L))
        assertEquals(1, LyricsParser.activeLineIndex(lines, 18_000L))
        assertEquals(2, LyricsParser.activeLineIndex(lines, 30_000L))
        assertEquals(3, LyricsParser.activeLineIndex(lines, 60_000L))
    }

    @Test fun `OfflineAudioLyrics extracts synced and plain lyrics from ID3v2 USLT and Vorbis comments`() {
        // 1. Synthetic ID3v2.4 tag carrying a UTF-8 USLT frame
        val lyricPayload = "[00:05.00]Hello from offline MP3\n[00:09.00]Zero network used"
        val usltBody = ByteArrayOutputStream().apply {
            write(3) // UTF-8 encoding
            write("eng".toByteArray(Charsets.ISO_8859_1))
            write(0) // empty descriptor + null terminator
            write(lyricPayload.toByteArray(Charsets.UTF_8))
        }.toByteArray()
        val frameSize = usltBody.size
        val tagSize = 10 + frameSize
        val id3Bytes = ByteArrayOutputStream().apply {
            write("ID3".toByteArray(Charsets.ISO_8859_1))
            write(byteArrayOf(4, 0, 0)) // v2.4.0, no flags
            write(synchsafe(tagSize))
            write("USLT".toByteArray(Charsets.ISO_8859_1))
            write(synchsafe(frameSize))
            write(byteArrayOf(0, 0)) // frame flags
            write(usltBody)
        }.toByteArray()

        val fromMp3 = OfflineAudioLyrics.extractFromBytes(id3Bytes)
        assertNotNull(fromMp3)
        assertTrue(fromMp3!!.isSynced)
        assertEquals(LyricsSource.EMBEDDED, fromMp3.source)
        assertEquals(2, fromMp3.lines.size)
        assertEquals("Hello from offline MP3", fromMp3.lines[0].text)

        // 2. Synthetic FLAC/Ogg Vorbis LYRICS= comment
        val vorbisEntry = "LYRICS=First offline verse\nSecond offline verse".toByteArray(Charsets.UTF_8)
        val vorbisBytes = ByteBuffer.allocate(16 + vorbisEntry.size)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put("fLaC".toByteArray(Charsets.ISO_8859_1))
            .putInt(0)
            .putInt(vorbisEntry.size)
            .put(vorbisEntry)
            .array()
        val fromFlac = OfflineAudioLyrics.extractFromBytes(vorbisBytes)
        assertNotNull(fromFlac)
        assertEquals(LyricsSource.EMBEDDED, fromFlac!!.source)
        assertTrue(fromFlac.plainText.contains("Second offline verse"))
    }

    @Test fun `LrcLibApi builds strictly HTTPS URLs and prefers duration-matched synced lyrics`() {
        val getUrl = LrcLibApi.getUrl("Nightcall", "Kavinsky", 258L)
        assertNotNull(getUrl)
        assertTrue(getUrl!!.startsWith("https://lrclib.net/api/get?"))
        assertTrue(getUrl.contains("track_name=Nightcall"))
        assertTrue(getUrl.contains("artist_name=Kavinsky"))
        assertTrue(getUrl.contains("duration=258"))
        assertNull(LrcLibApi.getUrl("Track", "Unknown artist", 200L))

        val searchJson = """
            [
              {"duration": 259.0, "plainLyrics": "Plain only", "syncedLyrics": null},
              {"duration": 258.0, "plainLyrics": "Plain fallback", "syncedLyrics": "[00:12.00]I'm giving you a night call"}
            ]
        """.trimIndent()
        val best = LrcLibApi.parseSearchResults(searchJson, targetDurationSec = 258L)
        assertNotNull(best)
        assertTrue(best!!.isSynced)
        assertEquals("I'm giving you a night call", best.lines.single().text)

        val instrumental = LrcLibApi.parseSingle("""{"instrumental": true}""")
        assertTrue(instrumental != null && instrumental.instrumental)
    }

    private fun synchsafe(value: Int): ByteArray = byteArrayOf(
        ((value ushr 21) and 0x7F).toByte(),
        ((value ushr 14) and 0x7F).toByte(),
        ((value ushr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte()
    )
}
