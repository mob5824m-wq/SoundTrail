package mob5824.soundtrail.app.playback

import android.media.MediaDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mob5824.soundtrail.app.integrations.TransportRule
import mob5824.soundtrail.app.integrations.httpRequestBytes
import java.io.IOException

/** Result of one byte-range HTTP chunk fetch. */
internal data class ChunkFetchResult(
    val bytes: ByteArray,
    /** Total stream size in bytes when known from `Content-Range` or `Content-Length`, else -1. */
    val totalSize: Long
)

/**
 * Pure, in-memory, chunk-prefetching byte buffer behind [BufferedHttpMediaDataSource].
 *
 * Android's built-in `MediaHTTPConnection` / `NuCachedSource2` keeps only a small sliding
 * cache (~200–256 KB, ~15 s of 128 kbps audio), so any network jitter, NAT idle reset, or
 * cache-boundary reconnect causes periodic audible blips. Fetching fixed 512 KiB ranged chunks
 * into a bounded in-memory LRU cache (12 MiB cap, freed on [close], never written to disk)
 * downloads a typical 3–4 MiB track completely into RAM within ~1–2 seconds and serves every
 * subsequent `readAt()` from memory with zero network stalls.
 */
internal class ChunkedStreamBuffer(
    private val chunkSize: Int = DEFAULT_CHUNK_SIZE,
    private val maxCachedChunks: Int = DEFAULT_MAX_CACHED_CHUNKS,
    private val prefetchAheadChunks: Int = DEFAULT_PREFETCH_AHEAD,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val fetcher: suspend (start: Long, end: Long) -> ChunkFetchResult?
) {
    companion object {
        const val DEFAULT_CHUNK_SIZE = 512 * 1024
        const val DEFAULT_MAX_CACHED_CHUNKS = 24 // 12 MiB cap in RAM
        const val DEFAULT_PREFETCH_AHEAD = 6     // ~3 MiB (~3 min of 128 kbps audio) ahead

        /** Extracts total byte length from HTTP 206 `Content-Range` or HTTP 200 `Content-Length`. */
        fun parseTotalSize(code: Int, contentRange: String?, contentLength: String?): Long {
            if (code == 206 && !contentRange.isNullOrBlank()) {
                val slash = contentRange.lastIndexOf('/')
                if (slash >= 0 && slash + 1 < contentRange.length) {
                    val total = contentRange.substring(slash + 1).trim().toLongOrNull()
                    if (total != null && total > 0L) return total
                }
            }
            if (code == 200 && !contentLength.isNullOrBlank()) {
                val total = contentLength.trim().toLongOrNull()
                if (total != null && total > 0L) return total
            }
            return -1L
        }
    }

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val cache = object : LinkedHashMap<Long, ByteArray>(maxCachedChunks, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?): Boolean =
            size > maxCachedChunks
    }
    private val inFlight = HashMap<Long, Deferred<ByteArray?>>()

    @Volatile
    private var totalSize: Long = -1L

    @Volatile
    private var closed: Boolean = false

    fun getSize(): Long {
        if (closed) return -1L
        val known = totalSize
        if (known >= 0L) return known
        // Fetch chunk 0 once so Content-Range tells MediaPlayer the exact stream length
        // and the first ~32 seconds of audio are already warm in RAM before prepare finishes.
        val first = loadChunkBlocking(0L) ?: return -1L
        schedulePrefetch(1L)
        val discovered = totalSize
        return if (discovered >= 0L) discovered else first.size.toLong()
    }

    @Throws(IOException::class)
    fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (closed || position < 0L) return -1
        if (size <= 0) return 0
        val known = totalSize
        if (known >= 0L && position >= known) return -1

        val chunkIndex = position / chunkSize
        val offsetInChunk = (position % chunkSize).toInt()
        val chunk = loadChunkBlocking(chunkIndex)
        if (chunk == null) {
            if (closed) return -1
            throw IOException("Failed to read audio chunk $chunkIndex")
        }
        schedulePrefetch(chunkIndex + 1L)

        if (offsetInChunk >= chunk.size) return -1
        val available = chunk.size - offsetInChunk
        val count = minOf(size, available, buffer.size - offset)
        if (count <= 0) return -1
        System.arraycopy(chunk, offsetInChunk, buffer, offset, count)
        return count
    }

    fun close() {
        closed = true
        scope.cancel()
        synchronized(lock) {
            cache.clear()
            inFlight.clear()
        }
    }

    private fun loadChunkBlocking(chunkIndex: Long): ByteArray? {
        if (closed) return null
        // Fast path: serve cached chunks directly from RAM with zero coroutine overhead.
        synchronized(lock) {
            cache[chunkIndex]?.let { return it }
        }
        val deferred = getOrStartChunk(chunkIndex) ?: return null
        return try {
            runBlocking { deferred.await() }
        } catch (_: CancellationException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun schedulePrefetch(fromChunkIndex: Long) {
        if (closed) return
        val known = totalSize
        val lastChunk = if (known > 0L) (known - 1L) / chunkSize else fromChunkIndex
        val endChunk = minOf(fromChunkIndex + prefetchAheadChunks - 1L, lastChunk)
        if (fromChunkIndex > endChunk) return
        scope.launch {
            var idx = fromChunkIndex
            while (idx <= endChunk && !closed) {
                val alreadyCached = synchronized(lock) { cache.containsKey(idx) }
                if (!alreadyCached) {
                    getOrStartChunk(idx)?.await()
                }
                idx += 1L
            }
        }
    }

    private fun getOrStartChunk(chunkIndex: Long): Deferred<ByteArray?>? {
        if (closed) return null
        val start = chunkIndex * chunkSize
        val known = totalSize
        if (known >= 0L && start >= known) return null

        synchronized(lock) {
            if (closed) return null
            cache[chunkIndex]?.let { cached ->
                return scope.async { cached }
            }
            inFlight[chunkIndex]?.let { existing ->
                return existing
            }
            val end = if (known > 0L) {
                minOf(start + chunkSize - 1L, known - 1L)
            } else {
                start + chunkSize - 1L
            }
            val job = scope.async {
                try {
                    fetchWithSingleRetry(chunkIndex, start, end)
                } finally {
                    synchronized(lock) {
                        inFlight.remove(chunkIndex)
                    }
                }
            }
            inFlight[chunkIndex] = job
            return job
        }
    }

    private suspend fun fetchWithSingleRetry(chunkIndex: Long, start: Long, end: Long): ByteArray? {
        for (attempt in 0..1) {
            if (closed) return null
            val result = try {
                fetcher(start, end)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (result != null && result.bytes.isNotEmpty()) {
                if (result.totalSize > 0L) {
                    totalSize = result.totalSize
                } else if (result.bytes.size < (end - start + 1L)) {
                    totalSize = start + result.bytes.size
                }
                synchronized(lock) {
                    if (!closed) {
                        cache[chunkIndex] = result.bytes
                    }
                }
                return result.bytes
            }
            if (attempt == 0 && !closed) {
                delay(250L)
            }
        }
        return null
    }
}

/**
 * Android [MediaDataSource] streaming a remote HTTPS audio URL through [ChunkedStreamBuffer]
 * and [httpRequestBytes] so playback reads from RAM instead of `MediaHTTPConnection`'s small
 * network cache. Audio stays strictly in memory and is released when the track stops or changes.
 */
internal class BufferedHttpMediaDataSource(
    private val url: String,
    headers: Map<String, String>
) : MediaDataSource() {

    private val baseHeaders: Map<String, String> = headers
        .filterKeys { !it.equals("Range", ignoreCase = true) }

    private val buffer = ChunkedStreamBuffer { start, end ->
        val reqHeaders = LinkedHashMap<String, String>(baseHeaders.size + 1).apply {
            putAll(baseHeaders)
            put("Range", "bytes=$start-$end")
        }
        val response = httpRequestBytes(
            address = url,
            headers = reqHeaders,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 15_000,
            maxBytes = ChunkedStreamBuffer.DEFAULT_CHUNK_SIZE + 65_536,
            acceptGzip = false,
            transport = TransportRule.HTTPS
        )
        if (response.isRedirect) return@ChunkedStreamBuffer null
        if (response.code != 206 && !(response.code == 200 && start == 0L)) {
            return@ChunkedStreamBuffer null
        }
        val total = ChunkedStreamBuffer.parseTotalSize(
            code = response.code,
            contentRange = response.header("content-range"),
            contentLength = response.header("content-length")
        )
        ChunkFetchResult(bytes = response.bytes, totalSize = total)
    }

    @Throws(IOException::class)
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        val read = this.buffer.readAt(position, buffer, offset, size)
        return read
    }

    @Throws(IOException::class)
    override fun getSize(): Long = buffer.getSize()

    @Throws(IOException::class)
    override fun close() {
        buffer.close()
    }
}
