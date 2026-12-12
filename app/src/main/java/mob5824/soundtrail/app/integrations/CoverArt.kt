package mob5824.soundtrail.app.integrations

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import mob5824.soundtrail.app.data.FileStore
import java.io.File
import java.net.URI
import java.util.Locale

/**
 * Pure rules for resolving, validating, and sizing album cover art.
 *
 * Kept free of Android framework types so every URL, content-type, downsampling, and cropping
 * decision is covered by JVM unit tests:
 *
 * - Cover lookups derive from the track's existing opaque link (`ytmusic:track:<videoId>` or
 *   `jellyfin:item:<itemId>`) or local audio filename — never by persisting web URLs, server
 *   addresses, or tokens into pins, playlists, backups, or sync payloads.
 * - Any optional runtime thumbnail hint from an InnerTube response must be `https://` on a known
 *   YouTube thumbnail host with no userinfo or whitespace; everything else is ignored.
 * - Non-square video thumbnails (such as YouTube's 320×180 `mqdefault.jpg`, whose center 180×180
 *   holds the 1:1 art-track cover) are cropped to their center square so lists, the now-playing
 *   bar, and media notifications never show letterbox bars.
 */
internal object CoverArtPolicy {
    const val DEFAULT_SHOW_ALBUM_COVERS = true
    const val SETTINGS_PREFS = "soundtrail_settings"
    const val PREF_SHOW_ALBUM_COVERS = "show_album_covers"

    /** Hard cap on a single downloaded cover payload (2 MiB). */
    const val MAX_COVER_BYTES = 2 * 1024 * 1024

    /** Target maximum edge in pixels (256×256 ARGB_8888 ≈ 256 KiB, safe for UI and Binder IPC). */
    const val MAX_DECODE_PX = 256

    /** Retry cooldown for missing or failed covers so scrolling does not hammer endpoints. */
    const val FAILURE_COOLDOWN_MS = 90_000L

    private val allowedYouTubeThumbHosts = setOf(
        "i.ytimg.com",
        "i9.ytimg.com",
        "img.youtube.com",
        "lh3.googleusercontent.com",
        "yt3.ggpht.com"
    )

    /**
     * Canonical in-memory cache key for a song's cover art, or null when the row has neither an
     * attached local file nor a recognized provider link.
     *
     * When both [localFile] and [url] exist, both appear in the key so a local file without
     * embedded ID3 tags can fall back cleanly to its provider cover without colliding.
     */
    fun cacheKey(url: String?, localFile: String? = null): String? {
        val cleanLocal = localFile?.trim()?.takeIf { it.isNotEmpty() }
        val linkKey = url?.let(MusicLinkParser::parse)?.let { link ->
            when (link.provider) {
                MusicProvider.YOUTUBE_MUSIC -> YouTubeMusicRef.videoId(link.url)?.let { "ytmusic:$it" }
                MusicProvider.JELLYFIN -> JellyfinRef.itemId(link.url)?.let { "jellyfin:$it" }
            }
        }
        return when {
            cleanLocal != null && linkKey != null -> "local:$cleanLocal|$linkKey"
            cleanLocal != null -> "local:$cleanLocal"
            else -> linkKey
        }
    }

    /**
     * Ordered HTTPS thumbnail URLs to try for a YouTube Music [videoId].
     *
     * `mqdefault.jpg` (320×180, ~10 KiB, served directly with HTTP 200 and no 4:3 black bars) is
     * preferred over `hqdefault.jpg` (480×360 with top/bottom black bars), with an optional
     * validated square thumbnail hint from a live InnerTube response tried first.
     */
    fun youTubeCandidates(videoId: String, hintedUrl: String? = null): List<String> {
        val cleanId = videoId.trim()
        if (!YouTubeMusicRef.isVideoId(cleanId)) return emptyList()
        val out = ArrayList<String>(3)
        val hint = hintedUrl?.trim()
        if (hint != null && isAllowedYouTubeThumbnail(hint)) {
            out.add(hint)
        }
        val mq = "https://i.ytimg.com/vi/$cleanId/mqdefault.jpg"
        val hq = "https://i.ytimg.com/vi/$cleanId/hqdefault.jpg"
        if (mq !in out) out.add(mq)
        if (hq !in out) out.add(hq)
        return out
    }

    /** Canonical in-memory cache key for a validated HTTPS YouTube playlist/collection thumbnail. */
    fun youTubeThumbnailKey(rawUrl: String?): String? {
        val clean = rawUrl?.trim() ?: return null
        return if (isAllowedYouTubeThumbnail(clean)) "ytthumb:$clean" else null
    }

    /** True only for direct HTTPS URLs on YouTube's public static image hosts. */
    fun isAllowedYouTubeThumbnail(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.any(Char::isWhitespace)) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        if (uri.scheme?.lowercase(Locale.ROOT) != "https") return false
        if (uri.userInfo != null || uri.fragment != null) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return host in allowedYouTubeThumbHosts
    }

    /** Rejects HTML/JSON error pages masquerading as HTTP 200 responses. */
    fun isImageContentType(contentType: String?): Boolean {
        if (contentType.isNullOrBlank()) return true
        val media = contentType.substringBefore(';').trim().lowercase(Locale.ROOT)
        if (media.isEmpty()) return true
        if (media.startsWith("text/") || media.contains("json") || media.contains("html")) return false
        return media.startsWith("image/") || media == "application/octet-stream"
    }

    /** Largest power-of-two `BitmapFactory.Options.inSampleSize` keeping the shorter side >= [maxDim]. */
    fun sampleSizeFor(width: Int, height: Int, maxDim: Int = MAX_DECODE_PX): Int {
        if (width <= 0 || height <= 0 || maxDim <= 0) return 1
        val minSide = minOf(width, height)
        var sample = 1
        while (minSide / (sample * 2) >= maxDim) {
            sample *= 2
        }
        return sample
    }

    /** Center-square crop `[left, top, side]` for any positive `[width, height]`. */
    fun squareCropBounds(width: Int, height: Int): IntArray {
        if (width <= 0 || height <= 0) return intArrayOf(0, 0, 0)
        val side = minOf(width, height)
        val left = (width - side) / 2
        val top = (height - side) / 2
        return intArrayOf(left, top, side)
    }
}

/**
 * Persists the listener's album-cover preference inside the existing `soundtrail_settings` file.
 *
 * Reusing `soundtrail_settings` avoids introducing a new SharedPreferences file that could fall
 * outside the backup exclusion comments enforced by `BackupRulesTest`.
 */
internal class CoverArtStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(CoverArtPolicy.SETTINGS_PREFS, Context.MODE_PRIVATE)

    var showAlbumCovers: Boolean
        get() = prefs.getBoolean(
            CoverArtPolicy.PREF_SHOW_ALBUM_COVERS,
            CoverArtPolicy.DEFAULT_SHOW_ALBUM_COVERS
        )
        set(value) {
            prefs.edit().putBoolean(CoverArtPolicy.PREF_SHOW_ALBUM_COVERS, value).apply()
        }
}

/**
 * Process-wide in-memory album cover loader.
 *
 * All network fetches go through [httpRequestBytes] (either directly with [TransportRule.HTTPS]
 * for YouTube Music thumbnails, or through [JellyfinService.primaryImageBytes] with
 * [TransportRule.JELLYFIN] and an `Authorization` header for the listener's own Jellyfin server).
 * Decoded bitmaps live strictly in an in-memory [LruCache] — nothing is written to disk, and
 * turning album covers off in Settings immediately drops cached images and blocks further fetches.
 */
internal class CoverArtLoader private constructor(context: Context) {
    companion object {
        private const val CACHE_MAX_KIB = 16 * 1024 // 16 MiB in-memory bitmap ceiling
        private const val MAX_HINTS = 256
        private const val MAX_FAILURES = 256

        @Volatile
        private var instance: CoverArtLoader? = null

        fun shared(context: Context): CoverArtLoader = instance ?: synchronized(this) {
            instance ?: CoverArtLoader(context.applicationContext).also { instance = it }
        }
    }

    private val appContext = context.applicationContext
    private val store = CoverArtStore(appContext)
    private val files = FileStore(appContext)
    private val jellyfin = JellyfinService(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _enabled = MutableStateFlow(store.showAlbumCovers)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val lock = Any()

    private val bitmapCache = object : LruCache<String, Bitmap>(CACHE_MAX_KIB) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    private val inFlight = HashMap<String, Deferred<Bitmap?>>()

    private val failedAtMs = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > MAX_FAILURES
    }

    private val youTubeThumbHints = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_HINTS
    }

    private val jellyfinAlbumHints = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_HINTS
    }

    /** Updates the persisted setting; turning covers off immediately cancels and clears RAM art. */
    fun setEnabled(show: Boolean) {
        store.showAlbumCovers = show
        _enabled.value = show
        if (!show) {
            val running: List<Deferred<Bitmap?>>
            synchronized(lock) {
                running = inFlight.values.toList()
                inFlight.clear()
                failedAtMs.clear()
                youTubeThumbHints.clear()
                jellyfinAlbumHints.clear()
                bitmapCache.evictAll()
            }
            running.forEach { it.cancel() }
        }
    }

    /** Records an ephemeral square thumbnail URL returned by a YouTube Music search or stream lookup. */
    fun hintYouTubeThumbnail(videoId: String, rawUrl: String?) {
        if (!_enabled.value) return
        val cleanId = videoId.trim()
        val cleanUrl = rawUrl?.trim() ?: return
        if (!YouTubeMusicRef.isVideoId(cleanId) || !CoverArtPolicy.isAllowedYouTubeThumbnail(cleanUrl)) return
        synchronized(lock) {
            youTubeThumbHints[cleanId] = cleanUrl
        }
    }

    /** Records an ephemeral parent album id returned by a Jellyfin track search. */
    fun hintJellyfinAlbum(itemId: String, albumId: String?) {
        if (!_enabled.value) return
        val cleanItem = itemId.trim()
        val cleanAlbum = albumId?.trim() ?: return
        if (!JellyfinRef.isItemId(cleanItem) || !JellyfinRef.isItemId(cleanAlbum)) return
        synchronized(lock) {
            jellyfinAlbumHints[cleanItem] = cleanAlbum
        }
    }

    /** Synchronous cache lookup so already-decoded covers draw on the first frame without flicker. */
    fun peek(url: String?, localFile: String? = null): Bitmap? {
        if (!_enabled.value) return null
        val key = CoverArtPolicy.cacheKey(url, localFile) ?: return null
        return synchronized(lock) { bitmapCache.get(key) }
    }

    /** Synchronous cache lookup for a validated YouTube collection/playlist thumbnail. */
    fun peekYouTubeThumbnail(rawUrl: String?): Bitmap? {
        if (!_enabled.value) return null
        val key = CoverArtPolicy.youTubeThumbnailKey(rawUrl) ?: return null
        return synchronized(lock) { bitmapCache.get(key) }
    }

    /** Loads and caches a square YouTube collection/playlist thumbnail in memory when covers are on. */
    suspend fun loadYouTubeThumbnail(rawUrl: String?): Bitmap? {
        if (!_enabled.value) return null
        val cleanUrl = rawUrl?.trim() ?: return null
        val key = CoverArtPolicy.youTubeThumbnailKey(cleanUrl) ?: return null
        val now = System.currentTimeMillis()
        val job: Deferred<Bitmap?> = synchronized(lock) {
            bitmapCache.get(key)?.let { return it }
            val lastFailure = failedAtMs[key]
            if (lastFailure != null && now - lastFailure < CoverArtPolicy.FAILURE_COOLDOWN_MS) {
                return null
            }
            inFlight[key] ?: scope.async {
                fetchDirectYouTubeThumbnail(cleanUrl)
            }.also { inFlight[key] = it }
        }
        val decoded = runCatching { job.await() }.getOrNull()
        synchronized(lock) {
            if (inFlight[key] === job) {
                inFlight.remove(key)
            }
            if (!_enabled.value) return null
            if (decoded != null) {
                failedAtMs.remove(key)
                bitmapCache.put(key, decoded)
            } else {
                failedAtMs[key] = System.currentTimeMillis()
            }
        }
        return decoded
    }

    private suspend fun fetchDirectYouTubeThumbnail(cleanUrl: String): Bitmap? =
        withContext(Dispatchers.IO) {
            if (!_enabled.value || !CoverArtPolicy.isAllowedYouTubeThumbnail(cleanUrl)) {
                return@withContext null
            }
            val response = runCatching {
                httpRequestBytes(
                    address = cleanUrl,
                    headers = mapOf("Accept" to "image/*"),
                    connectTimeoutMs = 6_000,
                    readTimeoutMs = 8_000,
                    maxBytes = CoverArtPolicy.MAX_COVER_BYTES,
                    acceptGzip = false,
                    transport = TransportRule.HTTPS
                )
            }.getOrNull() ?: return@withContext null
            if (response.code !in 200..299 || response.bytes.isEmpty()) return@withContext null
            if (!CoverArtPolicy.isImageContentType(response.header("content-type"))) return@withContext null
            decodeSquareBitmap(response.bytes)
        }

    /** Resolves and caches a square album cover bitmap, or returns null when disabled or unavailable. */
    suspend fun load(url: String?, localFile: String? = null): Bitmap? {
        if (!_enabled.value) return null
        val key = CoverArtPolicy.cacheKey(url, localFile) ?: return null
        val now = System.currentTimeMillis()
        val job: Deferred<Bitmap?> = synchronized(lock) {
            bitmapCache.get(key)?.let { return it }
            val lastFailure = failedAtMs[key]
            if (lastFailure != null && now - lastFailure < CoverArtPolicy.FAILURE_COOLDOWN_MS) {
                return null
            }
            inFlight[key] ?: scope.async {
                fetchBitmap(url, localFile)
            }.also { inFlight[key] = it }
        }
        val decoded = runCatching { job.await() }.getOrNull()
        synchronized(lock) {
            if (inFlight[key] === job) {
                inFlight.remove(key)
            }
            if (!_enabled.value) return null
            if (decoded != null) {
                failedAtMs.remove(key)
                bitmapCache.put(key, decoded)
            } else {
                failedAtMs[key] = System.currentTimeMillis()
            }
        }
        return decoded
    }

    private suspend fun fetchBitmap(url: String?, localFile: String?): Bitmap? {
        return withContext(Dispatchers.IO) {
            if (!_enabled.value) return@withContext null

            // 1. Local attached or downloaded audio file: extract embedded ID3/MP4/FLAC picture offline.
            val cleanLocal = localFile?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanLocal != null) {
                val file = files.fileFor(cleanLocal)
                val embedded = file?.let(::extractEmbeddedCover)
                if (embedded != null) return@withContext embedded
            }

            if (!_enabled.value) return@withContext null

            // 2. Provider link (YouTube Music thumbnail CDN or authenticated Jellyfin server).
            val link = url?.let(MusicLinkParser::parse) ?: return@withContext null
            when (link.provider) {
                MusicProvider.YOUTUBE_MUSIC -> {
                    val videoId = YouTubeMusicRef.videoId(link.url) ?: return@withContext null
                    val hint = synchronized(lock) { youTubeThumbHints[videoId] }
                    fetchYouTubeCover(videoId, hint)
                }
                MusicProvider.JELLYFIN -> {
                    val itemId = JellyfinRef.itemId(link.url) ?: return@withContext null
                    fetchJellyfinCover(itemId)
                }
            }
        }
    }

    private suspend fun fetchYouTubeCover(videoId: String, hint: String?): Bitmap? {
        for (candidate in CoverArtPolicy.youTubeCandidates(videoId, hint)) {
            if (!_enabled.value) return null
            val response = runCatching {
                httpRequestBytes(
                    address = candidate,
                    headers = mapOf("Accept" to "image/*"),
                    connectTimeoutMs = 6_000,
                    readTimeoutMs = 8_000,
                    maxBytes = CoverArtPolicy.MAX_COVER_BYTES,
                    acceptGzip = false,
                    transport = TransportRule.HTTPS
                )
            }.getOrNull() ?: continue
            if (response.code !in 200..299 || response.bytes.isEmpty()) continue
            if (!CoverArtPolicy.isImageContentType(response.header("content-type"))) continue
            val bitmap = decodeSquareBitmap(response.bytes)
            if (bitmap != null) return bitmap
        }
        return null
    }

    private suspend fun fetchJellyfinCover(itemId: String): Bitmap? {
        if (!jellyfin.connected || !_enabled.value) return null
        val directBytes = jellyfin.primaryImageBytes(
            rawItemId = itemId,
            maxPx = CoverArtPolicy.MAX_DECODE_PX,
            maxBytes = CoverArtPolicy.MAX_COVER_BYTES
        )
        if (directBytes != null) {
            decodeSquareBitmap(directBytes)?.let { return it }
        }
        if (!_enabled.value) return null
        // Audio tracks without embedded art inherit their parent MusicAlbum's cover in Jellyfin.
        val albumId = synchronized(lock) { jellyfinAlbumHints[itemId] }
            ?: jellyfin.albumIdForItem(itemId)?.also { resolved ->
                synchronized(lock) { jellyfinAlbumHints[itemId] = resolved }
            }
        if (albumId != null && albumId != itemId) {
            val albumBytes = jellyfin.primaryImageBytes(
                rawItemId = albumId,
                maxPx = CoverArtPolicy.MAX_DECODE_PX,
                maxBytes = CoverArtPolicy.MAX_COVER_BYTES
            )
            if (albumBytes != null) {
                decodeSquareBitmap(albumBytes)?.let { return it }
            }
        }
        return null
    }

    private fun extractEmbeddedCover(file: File): Bitmap? {
        if (!file.isFile || !file.canRead()) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val picture = retriever.embeddedPicture
            if (picture != null && picture.isNotEmpty() && picture.size <= CoverArtPolicy.MAX_COVER_BYTES) {
                decodeSquareBitmap(picture)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeSquareBitmap(bytes: ByteArray): Bitmap? {
        return try {
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = CoverArtPolicy.sampleSizeFor(
                    bounds.outWidth,
                    bounds.outHeight,
                    CoverArtPolicy.MAX_DECODE_PX
                )
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
            val crop = CoverArtPolicy.squareCropBounds(decoded.width, decoded.height)
            val left = crop[0]
            val top = crop[1]
            val side = crop[2]
            if (side <= 0) return decoded
            val square = if (left == 0 && top == 0 && side == decoded.width && side == decoded.height) {
                decoded
            } else {
                Bitmap.createBitmap(decoded, left, top, side, side).also {
                    if (it !== decoded) decoded.recycle()
                }
            }
            if (square.width > CoverArtPolicy.MAX_DECODE_PX) {
                Bitmap.createScaledBitmap(
                    square,
                    CoverArtPolicy.MAX_DECODE_PX,
                    CoverArtPolicy.MAX_DECODE_PX,
                    true
                ).also {
                    if (it !== square) square.recycle()
                }
            } else {
                square
            }
        } catch (_: Throwable) {
            null
        }
    }
}
