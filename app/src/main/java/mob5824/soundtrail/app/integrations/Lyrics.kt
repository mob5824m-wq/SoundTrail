package mob5824.soundtrail.app.integrations

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import mob5824.soundtrail.app.data.FileStore
import java.io.File
import java.io.RandomAccessFile
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import kotlin.math.abs

/** One timestamped line from a `.lrc` synced lyrics document. */
internal data class LyricLine(
    val timeMs: Long,
    val text: String
)

internal enum class LyricsSource(val label: String) {
    EMBEDDED("Embedded audio tags"),
    LRCLIB("LRCLIB")
}

/** Parsed lyrics for a track — either time-synced lines, plain verses, or an instrumental notice. */
internal data class LyricsDocument(
    val lines: List<LyricLine> = emptyList(),
    val plainText: String = "",
    val instrumental: Boolean = false,
    val source: LyricsSource
) {
    val isSynced: Boolean get() = lines.isNotEmpty()
    val hasContent: Boolean get() = instrumental || lines.isNotEmpty() || plainText.isNotBlank()
}

/**
 * Pure `.lrc` parser and playback-clock line matcher, free of Android framework types so every
 * timestamp shape and binary-search edge case is tested on the JVM.
 */
internal object LyricsParser {
    private val timeTagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offsetTagRegex = Regex("""^\s*\[offset:\s*([+-]?\d+)\s*]\s*$""", RegexOption.IGNORE_CASE)
    private val metadataTagRegex = Regex(
        """^\s*\[(?:ar|ti|al|au|by|length|re|ve|tool|id):[^\]]*]\s*$""",
        RegexOption.IGNORE_CASE
    )

    /** Parses `.lrc` text into sorted [LyricLine]s, applying any `[offset:+/-ms]` header. */
    fun parseLrc(raw: String): List<LyricLine> {
        if (raw.isBlank()) return emptyList()
        var offsetMs = 0L
        val parsed = ArrayList<LyricLine>()
        for (rawLine in raw.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val offsetMatch = offsetTagRegex.matchEntire(line)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }
            if (metadataTagRegex.matches(line)) continue
            val matches = timeTagRegex.findAll(line).toList()
            if (matches.isEmpty()) continue
            val lastTagEnd = matches.last().range.last + 1
            val lyricText = line.substring(lastTagEnd).trim()
            for (match in matches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = match.groupValues[3]
                val millis = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val rawTimeMs = minutes * 60_000L + seconds * 1_000L + millis
                val adjusted = (rawTimeMs + offsetMs).coerceAtLeast(0L)
                parsed.add(LyricLine(timeMs = adjusted, text = lyricText))
            }
        }
        return parsed
            .sortedBy { it.timeMs }
            .dropWhile { it.text.isEmpty() && parsed.any { line -> line.text.isNotEmpty() } }
    }

    /** Turns raw text (either `.lrc` or plain lyrics) into a [LyricsDocument], or null if blank. */
    fun fromText(raw: String, source: LyricsSource): LyricsDocument? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val synced = parseLrc(trimmed)
        return if (synced.isNotEmpty()) {
            LyricsDocument(
                lines = synced,
                plainText = synced.mapNotNull { it.text.takeIf(String::isNotBlank) }.joinToString("\n"),
                source = source
            )
        } else {
            LyricsDocument(plainText = trimmed, source = source)
        }
    }

    /**
     * Index of the active [LyricLine] at [positionMs], or `-1` when playback has not yet reached
     * the first timestamped line.
     */
    fun activeLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty() || positionMs < lines.first().timeMs) return -1
        var low = 0
        var high = lines.lastIndex
        var best = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                best = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return best
    }
}

/**
 * Pure byte-level offline lyrics extractor for attached or downloaded local audio files (ID3v2
 * `USLT`/`TXXX` frames in MP3, Vorbis `LYRICS` comments in FLAC/OGG, and `©lyr` atoms in M4A).
 *
 * Makes zero network requests and bounds file reads so large lossless files never spike memory.
 */
internal object OfflineAudioLyrics {
    private const val HEAD_READ_BYTES = 512 * 1024
    private const val TAIL_READ_BYTES = 192 * 1024

    fun readFromFile(file: File?): LyricsDocument? {
        if (file == null || !file.isFile || !file.canRead()) return null
        return runCatching {
            val length = file.length()
            if (length <= 0L) return null
            RandomAccessFile(file, "r").use { raf ->
                val headSize = minOf(length, HEAD_READ_BYTES.toLong()).toInt()
                val head = ByteArray(headSize)
                raf.readFully(head)
                extractFromBytes(head)?.let { return it }
                if (length > HEAD_READ_BYTES) {
                    val tailSize = minOf(length - headSize, TAIL_READ_BYTES.toLong()).toInt()
                    if (tailSize > 16) {
                        val tail = ByteArray(tailSize)
                        raf.seek(length - tailSize)
                        raf.readFully(tail)
                        return extractMp4Lyrics(tail)
                    }
                }
                null
            }
        }.getOrNull()
    }

    fun extractFromBytes(bytes: ByteArray): LyricsDocument? {
        if (bytes.size < 10) return null
        if (bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()) {
            extractId3v2Lyrics(bytes)?.let { return it }
        }
        extractVorbisCommentLyrics(bytes)?.let { return it }
        extractMp4Lyrics(bytes)?.let { return it }
        return null
    }

    private fun extractId3v2Lyrics(bytes: ByteArray): LyricsDocument? {
        val major = bytes[3].toInt() and 0xFF
        if (major !in 3..4 || bytes.size < 14) return null
        val tagSize = synchsafeInt(bytes, 6)
        val end = minOf(bytes.size, 10 + tagSize)
        var offset = 10
        val flags = bytes[5].toInt() and 0xFF
        if ((flags and 0x40) != 0 && offset + 4 <= end) {
            val extSize = if (major == 4) synchsafeInt(bytes, offset) else bigEndianInt(bytes, offset)
            offset += if (major == 4) extSize.coerceAtLeast(4) else (4 + extSize.coerceAtLeast(0))
        }
        while (offset + 10 <= end) {
            if (bytes[offset].toInt() == 0) break
            val frameId = String(bytes, offset, 4, Charsets.ISO_8859_1)
            val frameSize = if (major == 4) {
                synchsafeInt(bytes, offset + 4)
            } else {
                bigEndianInt(bytes, offset + 4)
            }
            offset += 10
            if (frameSize <= 0 || offset + frameSize > end) break
            if (frameId == "USLT" && frameSize > 4) {
                val encoding = bytes[offset].toInt() and 0xFF
                // 1 byte encoding + 3 bytes ISO-639-2 language, followed by null-terminated descriptor + text
                val payloadStart = offset + 4
                val payloadEnd = offset + frameSize
                val text = decodeDescriptorAndBody(bytes, payloadStart, payloadEnd, encoding)?.second
                if (!text.isNullOrBlank()) {
                    LyricsParser.fromText(text, LyricsSource.EMBEDDED)?.let { return it }
                }
            } else if (frameId == "TXXX" && frameSize > 2) {
                val encoding = bytes[offset].toInt() and 0xFF
                val pair = decodeDescriptorAndBody(bytes, offset + 1, offset + frameSize, encoding)
                val desc = pair?.first?.trim()?.uppercase().orEmpty()
                if ((desc == "LYRICS" || desc == "UNSYNCEDLYRICS") && !pair?.second.isNullOrBlank()) {
                    LyricsParser.fromText(pair!!.second, LyricsSource.EMBEDDED)?.let { return it }
                }
            }
            offset += frameSize
        }
        return null
    }

    private fun decodeDescriptorAndBody(
        bytes: ByteArray,
        start: Int,
        end: Int,
        encoding: Int
    ): Pair<String, String>? {
        if (start >= end) return null
        val charset: Charset = when (encoding) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        val doubleNull = encoding == 1 || encoding == 2
        var splitAt = -1
        if (doubleNull) {
            var i = start
            while (i + 1 < end) {
                if (bytes[i].toInt() == 0 && bytes[i + 1].toInt() == 0) {
                    splitAt = i
                    break
                }
                i += 2
            }
        } else {
            for (i in start until end) {
                if (bytes[i].toInt() == 0) {
                    splitAt = i
                    break
                }
            }
        }
        if (splitAt < 0) {
            val whole = String(bytes, start, end - start, charset).trim('\u0000')
            return "" to whole
        }
        val desc = String(bytes, start, splitAt - start, charset).trim('\u0000')
        val bodyStart = (splitAt + if (doubleNull) 2 else 1).coerceAtMost(end)
        val body = String(bytes, bodyStart, end - bodyStart, charset).trim('\u0000')
        return desc to body
    }

    private fun extractVorbisCommentLyrics(bytes: ByteArray): LyricsDocument? {
        val prefixes = listOf(
            "LYRICS=".toByteArray(Charsets.UTF_8),
            "UNSYNCEDLYRICS=".toByteArray(Charsets.UTF_8),
            "lyrics=".toByteArray(Charsets.UTF_8)
        )
        for (prefix in prefixes) {
            val idx = indexOfBytes(bytes, prefix, 0)
            if (idx >= 4) {
                val commentLen = ByteBuffer.wrap(bytes, idx - 4, 4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .int
                if (commentLen in (prefix.size + 1)..262_144 && idx + commentLen <= bytes.size) {
                    val valueStart = idx + prefix.size
                    val valueLen = commentLen - prefix.size
                    val text = String(bytes, valueStart, valueLen, Charsets.UTF_8)
                    LyricsParser.fromText(text, LyricsSource.EMBEDDED)?.let { return it }
                }
            }
        }
        return null
    }

    private fun extractMp4Lyrics(bytes: ByteArray): LyricsDocument? {
        val atom = byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte())
        val idx = indexOfBytes(bytes, atom, 0)
        if (idx < 4 || idx + 20 > bytes.size) return null
        val dataMarker = "data".toByteArray(Charsets.ISO_8859_1)
        val dataIdx = indexOfBytes(bytes, dataMarker, idx + 4)
        if (dataIdx < 4 || dataIdx - idx > 64 || dataIdx + 12 > bytes.size) return null
        val dataBoxSize = bigEndianInt(bytes, dataIdx - 4)
        val payloadStart = dataIdx + 12
        val payloadLen = dataBoxSize - 16
        if (payloadLen !in 1..262_144 || payloadStart + payloadLen > bytes.size) return null
        val text = String(bytes, payloadStart, payloadLen, Charsets.UTF_8)
        return LyricsParser.fromText(text, LyricsSource.EMBEDDED)
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, fromIndex: Int): Int {
        if (needle.isEmpty() || haystack.size - fromIndex < needle.size) return -1
        val limit = haystack.size - needle.size
        for (i in fromIndex.coerceAtLeast(0)..limit) {
            var match = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    match = false
                    break
                }
            }
            if (match) return i
        }
        return -1
    }

    private fun synchsafeInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)

    private fun bigEndianInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
}

/**
 * Client for LRCLIB (`https://lrclib.net`), an open, MIT-licensed synced-lyrics service requiring
 * no account, no API key, and no cookies.
 *
 * Strictly opt-in (off by default in Settings) and routed exclusively through [httpRequest] with
 * [TransportRule.HTTPS] and redirects refused.
 */
internal object LrcLibApi {
    const val BASE_URL = "https://lrclib.net"
    const val USER_AGENT = "Soundtrail/1.2 (https://github.com/mob5824m-wq/SoundTrail)"

    fun getUrl(title: String, artist: String, durationSec: Long? = null): String? {
        val cleanTitle = title.trim().take(140)
        val cleanArtist = artist.trim().take(140)
        if (cleanTitle.isEmpty() || cleanArtist.isEmpty() ||
            cleanArtist.equals("Unknown artist", ignoreCase = true)
        ) {
            return null
        }
        val base = "$BASE_URL/api/get?track_name=${encode(cleanTitle)}&artist_name=${encode(cleanArtist)}"
        return if (durationSec != null && durationSec in 1..7_200) {
            "$base&duration=$durationSec"
        } else {
            base
        }
    }

    fun searchUrl(title: String, artist: String): String? {
        val cleanTitle = title.trim().take(140)
        if (cleanTitle.isEmpty()) return null
        val cleanArtist = artist.trim().take(140)
            .takeUnless { it.equals("Unknown artist", ignoreCase = true) }
            .orEmpty()
        return if (cleanArtist.isNotEmpty()) {
            "$BASE_URL/api/search?track_name=${encode(cleanTitle)}&artist_name=${encode(cleanArtist)}"
        } else {
            "$BASE_URL/api/search?q=${encode(cleanTitle)}"
        }
    }

    fun parseSingle(body: String): LyricsDocument? = runCatching {
        parseEntry(JSONObject(body))
    }.getOrNull()

    fun parseSearchResults(body: String, targetDurationSec: Long? = null): LyricsDocument? = runCatching {
        val array = JSONArray(body)
        var bestSynced: Pair<Long, LyricsDocument>? = null
        var bestPlain: Pair<Long, LyricsDocument>? = null
        for (i in 0 until minOf(array.length(), 15)) {
            val obj = array.optJSONObject(i) ?: continue
            val doc = parseEntry(obj) ?: continue
            val itemDur = obj.optDouble("duration", -1.0).toLong()
            val penalty = if (targetDurationSec != null && targetDurationSec > 0 && itemDur > 0) {
                abs(targetDurationSec - itemDur)
            } else {
                i.toLong()
            }
            if (targetDurationSec != null && targetDurationSec > 0 && itemDur > 0 && penalty > 15L) {
                continue
            }
            if (doc.isSynced) {
                if (bestSynced == null || penalty < bestSynced.first) {
                    bestSynced = penalty to doc
                }
            } else if (bestPlain == null || penalty < bestPlain.first) {
                bestPlain = penalty to doc
            }
        }
        bestSynced?.second ?: bestPlain?.second
    }.getOrNull()

    private fun parseEntry(obj: JSONObject): LyricsDocument? {
        if (obj.optBoolean("instrumental", false)) {
            return LyricsDocument(instrumental = true, source = LyricsSource.LRCLIB)
        }
        val syncedRaw = if (obj.isNull("syncedLyrics")) {
            null
        } else {
            obj.optString("syncedLyrics", "").trim().takeIf { it.isNotEmpty() && it != "null" }
        }
        if (syncedRaw != null) {
            val lines = LyricsParser.parseLrc(syncedRaw)
            if (lines.isNotEmpty()) {
                val plainFallback = if (obj.isNull("plainLyrics")) "" else {
                    obj.optString("plainLyrics", "").trim().takeIf { it != "null" }.orEmpty()
                }
                return LyricsDocument(
                    lines = lines,
                    plainText = plainFallback,
                    source = LyricsSource.LRCLIB
                )
            }
        }
        val plainRaw = if (obj.isNull("plainLyrics")) {
            null
        } else {
            obj.optString("plainLyrics", "").trim().takeIf { it.isNotEmpty() && it != "null" }
        }
        if (plainRaw != null) {
            return LyricsDocument(plainText = plainRaw, source = LyricsSource.LRCLIB)
        }
        return null
    }

    suspend fun fetch(title: String, artist: String, durationMs: Long?): LyricsDocument? {
        val durationSec = durationMs?.takeIf { it > 0L }?.let { it / 1_000L }
        val headers = mapOf("User-Agent" to USER_AGENT)
        val directUrl = getUrl(title, artist, durationSec)
        if (directUrl != null) {
            val direct = runCatching {
                httpRequest(
                    address = directUrl,
                    headers = headers,
                    connectTimeoutMs = 7_000,
                    readTimeoutMs = 8_000,
                    transport = TransportRule.HTTPS
                )
            }.getOrNull()
            if (direct != null && !direct.isRedirect && direct.code in 200..299) {
                parseSingle(direct.body)?.let { return it }
            }
        }
        val fallbackUrl = searchUrl(title, artist) ?: return null
        val searched = runCatching {
            httpRequest(
                address = fallbackUrl,
                headers = headers,
                connectTimeoutMs = 7_000,
                readTimeoutMs = 8_000,
                transport = TransportRule.HTTPS
            )
        }.getOrNull() ?: return null
        if (searched.isRedirect || searched.code !in 200..299) return null
        return parseSearchResults(searched.body, durationSec)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

/**
 * Resolves lyrics for the currently playing song: always checks local offline audio tags first,
 * and queries LRCLIB only when the listener has opted into online synced lyrics in Settings.
 */
internal class LyricsRepository(private val files: FileStore) {
    private val lock = Any()
    private val cache = LruCache<String, LyricsDocument>(48)

    fun evictOnlineCache() {
        synchronized(lock) {
            val snapshot = cache.snapshot()
            for ((key, doc) in snapshot) {
                if (doc.source == LyricsSource.LRCLIB) {
                    cache.remove(key)
                }
            }
        }
    }

    suspend fun resolve(
        itemId: String,
        title: String,
        artist: String,
        durationMs: Long,
        localFileName: String?,
        onlineEnabled: Boolean
    ): LyricsDocument? = withContext(Dispatchers.IO) {
        val cacheKey = "${itemId}|${title.trim().lowercase()}|${artist.trim().lowercase()}|${localFileName.orEmpty()}"
        synchronized(lock) {
            cache.get(cacheKey)?.let { cached ->
                if (cached.source == LyricsSource.EMBEDDED || onlineEnabled) {
                    return@withContext cached
                }
            }
        }
        if (!localFileName.isNullOrBlank()) {
            val file = files.fileFor(localFileName)
            val embedded = OfflineAudioLyrics.readFromFile(file)
            if (embedded != null && embedded.hasContent) {
                synchronized(lock) { cache.put(cacheKey, embedded) }
                return@withContext embedded
            }
        }
        if (!onlineEnabled) return@withContext null
        val remote = LrcLibApi.fetch(title = title, artist = artist, durationMs = durationMs)
        if (remote != null && remote.hasContent) {
            synchronized(lock) { cache.put(cacheKey, remote) }
        }
        remote
    }
}
