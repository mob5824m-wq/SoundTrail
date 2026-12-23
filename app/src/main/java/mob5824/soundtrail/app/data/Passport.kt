package mob5824.soundtrail.app.data

import mob5824.soundtrail.app.integrations.MusicLinkParser
import mob5824.soundtrail.app.integrations.MusicProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Portable snapshot of a listener's SoundTrail Passport: every saved pin, every Sound Trail, and
 * the leg playlists referenced by those trails.
 *
 * Strictly privacy-safe: only opaque song links validated by [MusicLinkParser] (`ytmusic:track:`
 * or `jellyfin:item:`) are included — never server URLs, credentials, tokens, or local file URIs.
 */
internal data class PassportData(
    val version: Int = PassportFormat.VERSION,
    val pins: List<MusicPin>,
    val trails: List<SoundTrail>,
    val playlists: List<Playlist>
) {
    val isEmpty: Boolean get() = pins.isEmpty() && trails.isEmpty()
}

/** Summary of an additive, idempotent Passport import. */
internal data class PassportImportResult(
    val pinsAdded: Int,
    val trailsAdded: Int,
    val playlistsAdded: Int,
    val skippedDuplicates: Int
) {
    val totalAdded: Int get() = pinsAdded + trailsAdded + playlistsAdded
}

/**
 * Pure encoder/decoder for SoundTrail Passports.
 *
 * Supports two interchangeable representations:
 * - **Compact deep link / QR code** (`soundtrail://passport/<deflate+base64url>`): compressed so
 *   a typical collection of pins and trails fits cleanly into a single scannable QR code.
 * - **JSON file** (`*.soundtrail-passport.json`): human-readable and unbounded in size, for
 *   sharing large collections through any app or file picker.
 */
internal object PassportFormat {
    const val VERSION = 1
    const val URI_PREFIX = "soundtrail://passport/"
    const val COMPACT_PREFIX = "STPASS1:"
    const val MAX_QR_CHARS = 1350
    private const val MAX_DECOMPRESSED_BYTES = 512 * 1024

    /** Builds a clean, credential-free JSON representation of the listener's Passport. */
    fun toJson(
        pins: List<MusicPin>,
        trails: List<SoundTrail>,
        playlists: List<Playlist>
    ): String {
        val referencedPlaylistIds = trails
            .flatMap { it.legs }
            .map { it.playlistId }
            .filter { it.isNotBlank() }
            .toSet()
        val exportPlaylists = playlists.filter { it.id in referencedPlaylistIds }

        val root = JSONObject().put("v", VERSION)

        val pinsArr = JSONArray()
        for (pin in pins) {
            if (!pin.point.isValid()) continue
            val safeUrl = sanitizeSongLink(pin.url)
            pinsArr.put(
                JSONObject()
                    .put("i", pin.id)
                    .put("t", pin.title)
                    .put("a", pin.artist)
                    .put("p", pin.place)
                    .put("n", pin.note)
                    .put("u", safeUrl)
                    .put("la", roundCoord(pin.point.latitude))
                    .put("lo", roundCoord(pin.point.longitude))
                    .put("ic", pin.icon.key)
            )
        }
        root.put("pins", pinsArr)

        val trailsArr = JSONArray()
        for (trail in trails) {
            val legArr = JSONArray()
            for (leg in trail.legs) {
                legArr.put(
                    JSONObject()
                        .put("f", leg.fromPinId)
                        .put("to", leg.toPinId)
                        .put("pl", leg.playlistId)
                )
            }
            val pinIdArr = JSONArray()
            trail.pinIds.forEach { pinIdArr.put(it) }
            trailsArr.put(
                JSONObject()
                    .put("i", trail.id)
                    .put("n", trail.name)
                    .put("d", trail.note)
                    .put("ps", pinIdArr)
                    .put("lg", legArr)
            )
        }
        root.put("trails", trailsArr)

        val playlistsArr = JSONArray()
        for (pl in exportPlaylists) {
            val itemsArr = JSONArray()
            for (item in pl.items) {
                val safeUrl = sanitizeSongLink(item.url.orEmpty())
                if (safeUrl.isEmpty()) continue
                itemsArr.put(
                    JSONObject()
                        .put("i", item.id)
                        .put("t", item.title)
                        .put("a", item.artist)
                        .put("u", safeUrl)
                )
            }
            if (itemsArr.length() == 0) continue
            playlistsArr.put(
                JSONObject()
                    .put("i", pl.id)
                    .put("n", pl.name)
                    .put("it", itemsArr)
            )
        }
        root.put("playlists", playlistsArr)

        return root.toString()
    }

    /** Encodes the Passport as a compressed `soundtrail://passport/...` link suitable for QR or text sharing. */
    fun encodeCompact(
        pins: List<MusicPin>,
        trails: List<SoundTrail>,
        playlists: List<Playlist>
    ): String {
        val jsonBytes = toJson(pins, trails, playlists).toByteArray(StandardCharsets.UTF_8)
        val compressed = deflateRaw(jsonBytes)
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(compressed)
        return URI_PREFIX + encoded
    }

    /** True when [encoded] fits comfortably inside a scannable on-screen QR code. */
    fun fitsInQr(encoded: String): Boolean = encoded.length <= MAX_QR_CHARS

    /**
     * Parses a Passport from a `soundtrail://passport/...` URI (even inside surrounding message
     * text), a `STPASS1:...` code, or raw JSON file contents. Returns `null` if invalid.
     */
    fun parse(raw: String, nowMs: Long = System.currentTimeMillis()): PassportData? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val uriMatch = URI_TOKEN.find(trimmed)
        if (uriMatch != null) {
            val payload = uriMatch.groupValues[1]
            val json = inflateBase64Url(payload) ?: return null
            return parseJson(json, nowMs)
        }

        val compactMatch = COMPACT_TOKEN.find(trimmed)
        if (compactMatch != null) {
            val payload = compactMatch.groupValues[1]
            val json = inflateBase64Url(payload) ?: return null
            return parseJson(json, nowMs)
        }

        if (trimmed.startsWith("{")) {
            return parseJson(trimmed, nowMs)
        }
        return null
    }

    /** True when [raw] looks like a SoundTrail Passport link, code, or JSON payload. */
    fun looksLikePassport(raw: String): Boolean {
        val trimmed = raw.trim()
        if (URI_TOKEN.containsMatchIn(trimmed) || COMPACT_TOKEN.containsMatchIn(trimmed)) return true
        return trimmed.startsWith("{") && trimmed.contains("\"pins\"") && trimmed.contains("\"trails\"")
    }

    private fun parseJson(json: String, nowMs: Long): PassportData? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val version = obj.optInt("v", 0)
        if (version != VERSION) return null

        val pins = mutableListOf<MusicPin>()
        val pinsArr = obj.optJSONArray("pins") ?: JSONArray()
        for (idx in 0 until pinsArr.length()) {
            val p = pinsArr.optJSONObject(idx) ?: continue
            val lat = p.optDouble("la", Double.NaN)
            val lon = p.optDouble("lo", Double.NaN)
            val point = GeoPoint(lat, lon)
            if (!point.isValid()) continue
            val rawUrl = p.optString("u").trim()
            val parsedLink = MusicLinkParser.parse(rawUrl)
            val safeUrl = parsedLink?.url.orEmpty()
            val provider = parsedLink?.provider ?: MusicProvider.YOUTUBE_MUSIC
            val id = p.optString("i").trim().ifEmpty { "pass-pin-$idx-${point.latitude}-${point.longitude}" }
            val title = p.optString("t").trim().take(120)
            val place = p.optString("p").trim().take(120)
            if (title.isEmpty() && place.isEmpty()) continue
            pins += MusicPin(
                id = id.take(80),
                title = title.ifEmpty { place },
                artist = p.optString("a").trim().take(120),
                place = place.ifEmpty { "Somewhere special" },
                note = p.optString("n").trim().take(240),
                url = safeUrl,
                provider = provider,
                point = point,
                createdAt = nowMs,
                autoPlayOnArrival = false,
                icon = PinIcon.fromKey(p.optString("ic"))
            )
        }

        val playlists = mutableListOf<Playlist>()
        val playlistsArr = obj.optJSONArray("playlists") ?: JSONArray()
        for (idx in 0 until playlistsArr.length()) {
            val pl = playlistsArr.optJSONObject(idx) ?: continue
            val plId = pl.optString("i").trim().take(80)
            val plName = pl.optString("n").trim().take(100)
            if (plId.isEmpty() || plName.isEmpty()) continue
            val itemsArr = pl.optJSONArray("it") ?: JSONArray()
            val items = mutableListOf<PlaylistItem>()
            for (j in 0 until itemsArr.length()) {
                val it = itemsArr.optJSONObject(j) ?: continue
                val parsedLink = MusicLinkParser.parse(it.optString("u").trim()) ?: continue
                val title = it.optString("t").trim().take(120)
                if (title.isEmpty()) continue
                val itemId = it.optString("i").trim().ifEmpty { "pass-item-$plId-$j" }.take(80)
                items += PlaylistItem(
                    id = itemId,
                    title = title,
                    artist = it.optString("a").trim().take(120),
                    url = parsedLink.url,
                    provider = parsedLink.provider,
                    createdAt = nowMs
                )
            }
            if (items.isNotEmpty()) {
                playlists += Playlist(
                    id = plId,
                    name = plName,
                    items = items,
                    createdAt = nowMs
                )
            }
        }

        val validPinIds = pins.map { it.id }.toSet()
        val trails = mutableListOf<SoundTrail>()
        val trailsArr = obj.optJSONArray("trails") ?: JSONArray()
        for (idx in 0 until trailsArr.length()) {
            val tr = trailsArr.optJSONObject(idx) ?: continue
            val trId = tr.optString("i").trim().ifEmpty { "pass-trail-$idx" }.take(80)
            val trName = tr.optString("n").trim().take(100)
            if (trName.isEmpty()) continue
            val pinIdArr = tr.optJSONArray("ps") ?: JSONArray()
            val pinIds = mutableListOf<String>()
            for (j in 0 until pinIdArr.length()) {
                val pid = pinIdArr.optString(j).trim()
                if (pid in validPinIds) pinIds += pid
            }
            if (pinIds.size < 2) continue
            val legArr = tr.optJSONArray("lg") ?: JSONArray()
            val legs = mutableListOf<TrailLeg>()
            for (j in 0 until legArr.length()) {
                val lg = legArr.optJSONObject(j) ?: continue
                val from = lg.optString("f").trim()
                val to = lg.optString("to").trim()
                val plId = lg.optString("pl").trim()
                if (from in validPinIds && to in validPinIds && plId.isNotEmpty()) {
                    legs += TrailLeg(fromPinId = from, toPinId = to, playlistId = plId)
                }
            }
            trails += SoundTrail(
                id = trId,
                name = trName,
                note = tr.optString("d").trim().take(240),
                pinIds = pinIds,
                createdAt = nowMs,
                legs = legs
            )
        }

        return PassportData(
            version = version,
            pins = pins,
            trails = trails,
            playlists = playlists
        )
    }

    private fun sanitizeSongLink(raw: String): String =
        MusicLinkParser.parse(raw.trim())?.url.orEmpty()

    private fun roundCoord(value: Double): Double =
        kotlin.math.round(value * 100_000.0) / 100_000.0

    private fun deflateRaw(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        return try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(input.size)
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                if (count <= 0) break
                out.write(buf, 0, count)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun inflateBase64Url(encoded: String): String? {
        val compressed = runCatching { Base64.getUrlDecoder().decode(encoded) }.getOrNull() ?: return null
        val inflater = Inflater(true)
        return try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count <= 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                    return null
                }
                if (out.size() + count > MAX_DECOMPRESSED_BYTES) return null
                out.write(buf, 0, count)
            }
            String(out.toByteArray(), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private val URI_TOKEN = Regex("soundtrail://passport/([A-Za-z0-9_-]+)")
    private val COMPACT_TOKEN = Regex("STPASS1:([A-Za-z0-9_-]+)")
}
