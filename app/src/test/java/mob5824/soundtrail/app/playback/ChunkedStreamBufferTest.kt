package mob5824.soundtrail.app.playback

import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import mob5824.soundtrail.app.MainSources
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class ChunkedStreamBufferTest {

    @Test fun `parseTotalSize reads Content-Range for 206 and Content-Length for 200`() {
        assertEquals(3_264_188L, ChunkedStreamBuffer.parseTotalSize(206, "bytes 0-524287/3264188", "524288"))
        assertEquals(1_048_576L, ChunkedStreamBuffer.parseTotalSize(200, null, "1048576"))
        assertEquals(-1L, ChunkedStreamBuffer.parseTotalSize(206, "bytes 0-524287/*", null))
        assertEquals(-1L, ChunkedStreamBuffer.parseTotalSize(403, null, "123"))
    }

    @Test fun `buffer reads seamlessly across chunks, handles seeks and EOF, and serves hits from RAM`() {
        val payload = ByteArray(250) { (it and 0xFF).toByte() }
        val fetchCount = AtomicInteger(0)
        val buffer = ChunkedStreamBuffer(
            chunkSize = 64,
            maxCachedChunks = 8,
            prefetchAheadChunks = 2,
            dispatcher = Dispatchers.IO
        ) { start, end ->
            fetchCount.incrementAndGet()
            val from = start.toInt()
            val to = minOf(end.toInt() + 1, payload.size)
            ChunkFetchResult(payload.copyOfRange(from, to), payload.size.toLong())
        }
        try {
            assertEquals(250L, buffer.getSize())

            // Read the entire stream sequentially in odd-sized slices.
            val out = ByteArray(250)
            var pos = 0
            while (pos < out.size) {
                val n = buffer.readAt(pos.toLong(), out, pos, minOf(37, out.size - pos))
                assertTrue("expected positive read at $pos", n > 0)
                pos += n
            }
            assertArrayEquals(payload, out)

            // Past EOF returns -1.
            assertEquals(-1, buffer.readAt(250L, ByteArray(16), 0, 16))

            // Re-reading from the beginning must hit RAM with zero additional network calls.
            val before = fetchCount.get()
            val reread = ByteArray(64)
            assertEquals(64, buffer.readAt(0L, reread, 0, 64))
            assertArrayEquals(payload.copyOfRange(0, 64), reread)
            assertEquals(before, fetchCount.get())
        } finally {
            buffer.close()
        }
    }

    @Test fun `buffer retries a transient chunk failure once and throws IOException on persistent error`() {
        val payload = ByteArray(128) { it.toByte() }
        val attempts = AtomicInteger(0)
        val flaky = ChunkedStreamBuffer(
            chunkSize = 64,
            maxCachedChunks = 4,
            prefetchAheadChunks = 0,
            dispatcher = Dispatchers.IO
        ) { start, end ->
            if (attempts.incrementAndGet() == 1) return@ChunkedStreamBuffer null
            val from = start.toInt()
            val to = minOf(end.toInt() + 1, payload.size)
            ChunkFetchResult(payload.copyOfRange(from, to), payload.size.toLong())
        }
        try {
            val out = ByteArray(64)
            assertEquals(64, flaky.readAt(0L, out, 0, 64))
            assertArrayEquals(payload.copyOfRange(0, 64), out)
            assertEquals(2, attempts.get())
        } finally {
            flaky.close()
        }

        val broken = ChunkedStreamBuffer(
            chunkSize = 64,
            maxCachedChunks = 4,
            prefetchAheadChunks = 0,
            dispatcher = Dispatchers.IO
        ) { _, _ -> null }
        try {
            try {
                broken.readAt(0L, ByteArray(16), 0, 16)
                fail("expected IOException on persistent fetch failure")
            } catch (_: IOException) {
                // expected
            }
            broken.close()
            assertEquals(-1, broken.readAt(0L, ByteArray(16), 0, 16))
        } finally {
            broken.close()
        }
    }

    @Test fun `buffered media data source uses HTTPS httpRequestBytes and stays strictly in memory`() {
        val source = MainSources.read("playback/BufferedHttpMediaDataSource.kt")
        assertTrue(source.contains("httpRequestBytes("))
        assertTrue(source.contains("TransportRule.HTTPS"))
        assertTrue(source.contains("acceptGzip = false"))
        assertFalse("YouTube streams must never be written to disk", source.contains("FileOutputStream"))
        assertFalse("YouTube streams must never be written to disk", source.contains("openFileOutput"))
    }
}
