package mob5824.soundtrail.app.integrations

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import mob5824.soundtrail.app.data.GeoPoint
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt

/** One geocoded place or street address returned for the pin editor. */
internal data class AddressMatch(
    /** Short place name or street address suitable for prefilling a pin's place label. */
    val label: String,
    /** Remaining address context (street, city, state, country) shown beneath [label]. */
    val detail: String,
    val point: GeoPoint
) {
    /** Compact single-line summary used once selected. */
    val summary: String
        get() = if (detail.isBlank()) label else "$label, $detail"
}

/**
 * OpenStreetMap address search for dropping pins by street address or place name.
 *
 * Uses **Photon** (`photon.komoot.io`, Apache-2.0, built for type-ahead address lookup) as the
 * primary endpoint and falls back to **Nominatim** (`nominatim.openstreetmap.org`, GPLv2,
 * official OpenStreetMap geocoder) when Photon is unreachable or an explicit search finds no
 * matches. Both are free-software, no-API-key services reached strictly over HTTPS through
 * [httpRequest] with redirects disabled. Only the typed query text is sent — device GPS and
 * saved pins never leave the phone.
 */
internal object AddressGeocoder {

    const val MIN_QUERY_LENGTH = 3
    const val DEBOUNCE_MS = 450L
    const val MAX_RESULTS = 6
    const val MAX_CACHED_QUERIES = 16

    private const val PHOTON_BASE = "https://photon.komoot.io/api/"
    private const val NOMINATIM_BASE = "https://nominatim.openstreetmap.org/search"
    private const val USER_AGENT = "Soundtrail/1.1 (+https://github.com/mob5824m-wq/SoundTrail)"

    /** Respects Nominatim's 1 req/s usage policy even if fallback is triggered repeatedly. */
    private const val MIN_NOMINATIM_INTERVAL_MS = 1_100L
    private val nominatimLock = Any()
    private var lastNominatimAtMs = 0L

    private val whitespace = Regex("\\s+")

    fun normalizeQuery(raw: String): String =
        raw.trim().replace(whitespace, " ").take(140)

    fun cacheKey(raw: String): String = normalizeQuery(raw).lowercase(Locale.ROOT)

    fun shouldAutoSearch(query: String): Boolean = normalizeQuery(query).length >= MIN_QUERY_LENGTH

    fun photonUrl(query: String, limit: Int = MAX_RESULTS): String {
        val clean = normalizeQuery(query)
        return "$PHOTON_BASE?${form("q" to clean, "limit" to limit.coerceIn(1, 10).toString())}"
    }

    fun nominatimUrl(query: String, limit: Int = MAX_RESULTS): String {
        val clean = normalizeQuery(query)
        return "$NOMINATIM_BASE?${
            form(
                "q" to clean,
                "format" to "jsonv2",
                "addressdetails" to "1",
                "limit" to limit.coerceIn(1, 10).toString()
            )
        }"
    }

    /**
     * Resolves a street address or place query to coordinates.
     *
     * Live typing queries Photon only (which is explicitly designed for autocomplete). When
     * [allowFallback] is true (explicit keyboard Search / Retry) or Photon returns an error,
     * Nominatim is queried as a fallback.
     */
    suspend fun search(query: String, allowFallback: Boolean = false): List<AddressMatch> {
        val clean = normalizeQuery(query)
        if (clean.isEmpty()) return emptyList()

        val headers = mapOf("User-Agent" to USER_AGENT)
        var photonError: Exception? = null
        try {
            val response = httpRequest(
                address = photonUrl(clean),
                headers = headers,
                connectTimeoutMs = 8_000,
                readTimeoutMs = 8_000,
                transport = TransportRule.HTTPS
            )
            if (response.code in 200..299 && !response.isRedirect) {
                val parsed = parsePhoton(response.body)
                if (parsed.isNotEmpty() || !allowFallback) {
                    return parsed
                }
            } else {
                photonError = IOException("Address lookup failed (HTTP ${response.code}).")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            photonError = e
        }

        if (!canCallNominatim()) {
            if (photonError != null) {
                throw IOException("Address search is temporarily unavailable. Try again in a moment.")
            }
            return emptyList()
        }

        try {
            val response = httpRequest(
                address = nominatimUrl(clean),
                headers = headers,
                connectTimeoutMs = 8_000,
                readTimeoutMs = 8_000,
                transport = TransportRule.HTTPS
            )
            if (response.code in 200..299 && !response.isRedirect) {
                return parseNominatim(response.body)
            }
            throw IOException("Address lookup failed (HTTP ${response.code}).")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Couldn't reach OpenStreetMap address search. Check your connection.")
        }
    }

    private fun canCallNominatim(): Boolean {
        val now = System.currentTimeMillis()
        synchronized(nominatimLock) {
            if (now - lastNominatimAtMs < MIN_NOMINATIM_INTERVAL_MS) return false
            lastNominatimAtMs = now
            return true
        }
    }

    /** Parses a Photon GeoJSON FeatureCollection into deduplicated [AddressMatch] entries. */
    fun parsePhoton(body: String, limit: Int = MAX_RESULTS): List<AddressMatch> {
        if (body.isBlank() || limit <= 0) return emptyList()
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val features = root.optJSONArray("features") ?: return emptyList()
        val out = ArrayList<AddressMatch>(minOf(features.length(), limit))
        val seen = HashSet<String>()

        for (i in 0 until features.length()) {
            if (out.size >= limit) break
            val feature = features.optJSONObject(i) ?: continue
            val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            if (coords.length() < 2) continue
            val lon = coords.optDouble(0, Double.NaN)
            val lat = coords.optDouble(1, Double.NaN)
            val point = GeoPoint(lat, lon)
            if (!point.isValid()) continue

            val props = feature.optJSONObject("properties") ?: continue
            val name = props.optString("name").trim()
            val houseNumber = props.optString("housenumber").trim()
            val street = props.optString("street").trim()
            val city = props.optString("city").trim().ifBlank {
                props.optString("locality").trim().ifBlank {
                    props.optString("district").trim()
                }
            }
            val state = props.optString("state").trim()
            val country = props.optString("country").trim()

            val streetLine = listOf(houseNumber, street).filter { it.isNotBlank() }.joinToString(" ")
            val label = name.ifBlank {
                streetLine.ifBlank {
                    city.ifBlank { state.ifBlank { country } }
                }
            }
            if (label.isBlank()) continue

            val detailParts = ArrayList<String>(4)
            for (part in listOf(streetLine, city, state, country)) {
                if (part.isBlank()) continue
                if (part.equals(label, ignoreCase = true)) continue
                if (detailParts.none { it.equals(part, ignoreCase = true) }) {
                    detailParts.add(part)
                }
            }
            val detail = detailParts.joinToString(", ")

            val dedupeKey = dedupeKey(label, point)
            if (seen.add(dedupeKey)) {
                out.add(AddressMatch(label = label.take(100), detail = detail.take(160), point = point))
            }
        }
        return out
    }

    /** Parses a Nominatim JSONv2 array response into deduplicated [AddressMatch] entries. */
    fun parseNominatim(body: String, limit: Int = MAX_RESULTS): List<AddressMatch> {
        if (body.isBlank() || limit <= 0) return emptyList()
        val array = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        val out = ArrayList<AddressMatch>(minOf(array.length(), limit))
        val seen = HashSet<String>()

        for (i in 0 until array.length()) {
            if (out.size >= limit) break
            val item = array.optJSONObject(i) ?: continue
            val lat = item.optString("lat").trim().toDoubleOrNull() ?: continue
            val lon = item.optString("lon").trim().toDoubleOrNull() ?: continue
            val point = GeoPoint(lat, lon)
            if (!point.isValid()) continue

            val address = item.optJSONObject("address")
            val name = item.optString("name").trim()
            val houseNumber = address?.optString("house_number").orEmpty().trim()
            val road = address?.optString("road").orEmpty().trim()
            val city = address?.let {
                it.optString("city").trim()
                    .ifBlank { it.optString("town").trim() }
                    .ifBlank { it.optString("village").trim() }
                    .ifBlank { it.optString("municipality").trim() }
            }.orEmpty()
            val state = address?.optString("state").orEmpty().trim()
            val country = address?.optString("country").orEmpty().trim()
            val displayName = item.optString("display_name").trim()

            val streetLine = listOf(houseNumber, road).filter { it.isNotBlank() }.joinToString(" ")
            val label = name.ifBlank {
                streetLine.ifBlank {
                    displayName.substringBefore(',').trim()
                }
            }
            if (label.isBlank()) continue

            val detailParts = ArrayList<String>(4)
            for (part in listOf(streetLine, city, state, country)) {
                if (part.isBlank()) continue
                if (part.equals(label, ignoreCase = true)) continue
                if (detailParts.none { it.equals(part, ignoreCase = true) }) {
                    detailParts.add(part)
                }
            }
            val detail = if (detailParts.isNotEmpty()) {
                detailParts.joinToString(", ")
            } else {
                displayName.substringAfter(',', "").trim()
            }

            val dedupeKey = dedupeKey(label, point)
            if (seen.add(dedupeKey)) {
                out.add(AddressMatch(label = label.take(100), detail = detail.take(160), point = point))
            }
        }
        return out
    }

    /** Collapses duplicate OSM nodes representing the same named address within ~10 m. */
    private fun dedupeKey(label: String, point: GeoPoint): String {
        val latBucket = (point.latitude * 10_000.0).roundToInt()
        val lonBucket = (point.longitude * 10_000.0).roundToInt()
        return "${label.lowercase(Locale.ROOT)}|$latBucket|$lonBucket"
    }
}
