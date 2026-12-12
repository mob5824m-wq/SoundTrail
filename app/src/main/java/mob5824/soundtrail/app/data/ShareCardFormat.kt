package mob5824.soundtrail.app.data

import org.json.JSONArray
import org.json.JSONObject
import mob5824.soundtrail.app.integrations.MusicLinkParser
import java.util.Locale

/** Parsed contents of a shared `.soundtrail.json` pin or route card. */
internal data class SharePackage(
    val pins: List<MusicPin>,
    val trails: List<SoundTrail>
) {
    val isEmpty: Boolean get() = pins.isEmpty() && trails.isEmpty()
}

/**
 * Portable, privacy-safe JSON format for sharing a single [MusicPin] or a multi-stop [SoundTrail]
 * route between Soundtrail devices.
 *
 * Carries only the song's opaque provider id (`ytmusic:track:<videoId>` or `jellyfin:item:<id>`),
 * title, artist, place label, memory note, and coordinates — never credentials, server URLs, sync
 * keys, Home coordinates, pre-approval flags, or local audio filenames.
 */
internal object ShareCardFormat {
    const val FORMAT = "soundtrail-share"
    const val VERSION = 1
    const val MAX_CHARS = 2_000_000

    fun isShareDocument(raw: String): Boolean {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{") || trimmed.length > MAX_CHARS) return false
        return runCatching { JSONObject(trimmed).optString("format") == FORMAT }.getOrDefault(false)
    }

    fun exportPin(pin: MusicPin, exportedAt: Long = System.currentTimeMillis()): String {
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("kind", "pin")
            .put("exportedAt", exportedAt)
            .put("pins", JSONArray().put(sanitizedPinJson(pin)))
        return root.toString(2)
    }

    fun exportTrail(
        trail: SoundTrail,
        allPins: List<MusicPin>,
        exportedAt: Long = System.currentTimeMillis()
    ): String {
        val stops = SoundTrailLogic.orderedPins(trail, allPins)
        val orderedIds = stops.map { it.id }
        val trailObj = JSONObject()
            .put("id", trail.id)
            .put("name", trail.name.take(60))
            .put("note", trail.note.take(200))
            .put("createdAt", trail.createdAt)
            .put("pinIds", JSONArray().also { arr -> orderedIds.forEach { arr.put(it) } })
        val pinsArr = JSONArray().also { arr -> stops.forEach { arr.put(sanitizedPinJson(it)) } }
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("kind", "trail")
            .put("exportedAt", exportedAt)
            .put("trail", trailObj)
            .put("pins", pinsArr)
        return root.toString(2)
    }

    fun parse(text: String): SharePackage {
        if (text.length > MAX_CHARS) {
            throw BackupException("That shared card is too large to import.")
        }
        val root = runCatching { JSONObject(text.trim()) }.getOrElse {
            throw BackupException("That file is not a readable Soundtrail share card.")
        }
        if (root.optString("format") != FORMAT) {
            throw BackupException("That file is not a Soundtrail share card.")
        }
        val version = runCatching { root.getInt("version") }.getOrElse {
            throw BackupException("That share card has no usable version number.")
        }
        if (version < 1) {
            throw BackupException("That share card has no usable version number.")
        }
        if (version > VERSION) {
            throw BackupException("That share card came from a newer Soundtrail — update the app first.")
        }

        val pinsArray = root.optJSONArray("pins") ?: JSONArray()
        val pins = (0 until pinsArray.length()).mapNotNull { idx ->
            runCatching { parseSanitizedPin(pinsArray.getJSONObject(idx)) }.getOrNull()
        }.distinctBy { it.id }

        val validPinIds = pins.mapTo(HashSet()) { it.id }
        val trails = ArrayList<SoundTrail>(2)
        root.optJSONObject("trail")?.let { obj ->
            parseTrail(obj, validPinIds)?.let(trails::add)
        }
        root.optJSONArray("trails")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseTrail(obj, validPinIds)?.let(trails::add)
            }
        }
        return SharePackage(
            pins = pins,
            trails = trails.distinctBy { it.id }
        )
    }

    fun safeFileSlug(rawTitle: String): String {
        val slug = rawTitle.trim()
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(40)
        return slug.ifEmpty { "soundtrail" }
    }

    private fun sanitizedPinJson(pin: MusicPin): JSONObject = JSONObject().apply {
        put("id", pin.id)
        put("title", pin.title.take(120))
        put("artist", pin.artist.take(120))
        put("place", pin.place.take(100))
        put("note", pin.note.take(280))
        put("url", pin.url)
        put("lat", pin.point.latitude)
        put("lon", pin.point.longitude)
        put("createdAt", pin.createdAt)
    }

    private fun parseSanitizedPin(entry: JSONObject): MusicPin? {
        val id = entry.optString("id", "").trim().takeIf { it.isNotEmpty() } ?: return null
        val title = entry.optString("title", "").trim().takeIf { it.isNotEmpty() } ?: return null
        val link = MusicLinkParser.parse(entry.optString("url", "")) ?: return null
        val point = GeoPoint(entry.getDouble("lat"), entry.getDouble("lon"))
        if (!point.isValid()) return null
        return MusicPin(
            id = id.take(80),
            title = title.take(120),
            artist = entry.optString("artist", "").trim().take(120),
            place = entry.optString("place", "Somewhere special").trim().ifBlank { "Somewhere special" }.take(100),
            note = entry.optString("note", "").trim().take(280),
            url = link.url,
            provider = link.provider,
            point = point,
            createdAt = entry.optLong("createdAt", System.currentTimeMillis()),
            // Never auto-approve an imported pin silently; the recipient approves places themselves.
            autoPlayOnArrival = false
        )
    }

    private fun parseTrail(entry: JSONObject, knownPinIds: Set<String>): SoundTrail? {
        val id = entry.optString("id", "").trim().takeIf { it.isNotEmpty() } ?: return null
        val name = entry.optString("name", "").trim().takeIf { it.isNotEmpty() } ?: return null
        val arr = entry.optJSONArray("pinIds") ?: return null
        val ids = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val pid = arr.optString(i, "").trim()
            if (pid.isNotEmpty() && (knownPinIds.isEmpty() || pid in knownPinIds) && pid !in ids) {
                ids.add(pid)
            }
        }
        if (ids.size < 2) return null
        return SoundTrail(
            id = id.take(80),
            name = name.take(60),
            note = entry.optString("note", "").trim().take(200),
            pinIds = ids,
            createdAt = entry.optLong("createdAt", System.currentTimeMillis())
        )
    }
}
