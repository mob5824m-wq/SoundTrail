package mob5824.soundtrail.app.integrations

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mob5824.soundtrail.app.data.GeoPoint
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Resolves road-following polylines between two saved pins for drawing Sound Trails on the map.
 *
 * Uses OSRM's public OpenStreetMap routing endpoint (`router.project-osrm.org`, BSD-2-Clause free
 * software, no API key) over strict HTTPS via [httpRequest]. Whenever the device is offline, the
 * two pins are far from any mapped road (for example across water or off-trail), or the server is
 * unavailable, callers fall back seamlessly to a straight line between the two pins.
 */
internal object RoadRouter {

    private const val OSRM_BASE = "https://router.project-osrm.org/route/v1/driving/"
    private const val USER_AGENT = "Soundtrail/2.0 (Android; F-Droid)"
    private const val MIN_ROUTE_DISTANCE_METERS = 30.0
    private const val MAX_ROUTE_DISTANCE_METERS = 250_000.0
    private const val MAX_ROAD_SNAP_METERS = 1_500.0
    private const val MAX_CACHE_ENTRIES = 128

    /** Rounded endpoint pair (~11 m precision) used to cache road polylines in memory. */
    data class SegmentKey(
        val fromLatE4: Int,
        val fromLonE4: Int,
        val toLatE4: Int,
        val toLonE4: Int
    )

    private val cache = ConcurrentHashMap<SegmentKey, List<GeoPoint>>()

    fun keyFor(from: GeoPoint, to: GeoPoint): SegmentKey = SegmentKey(
        fromLatE4 = (from.latitude * 10_000.0).roundToInt(),
        fromLonE4 = (from.longitude * 10_000.0).roundToInt(),
        toLatE4 = (to.latitude * 10_000.0).roundToInt(),
        toLonE4 = (to.longitude * 10_000.0).roundToInt()
    )

    /** Builds the strict-HTTPS OSRM driving route URL in `lon,lat;lon,lat` order. */
    fun osrmUrl(from: GeoPoint, to: GeoPoint): String {
        val fromLon = String.format(Locale.US, "%.5f", from.longitude)
        val fromLat = String.format(Locale.US, "%.5f", from.latitude)
        val toLon = String.format(Locale.US, "%.5f", to.longitude)
        val toLat = String.format(Locale.US, "%.5f", to.latitude)
        return "$OSRM_BASE$fromLon,$fromLat;$toLon,$toLat?overview=simplified&geometries=geojson"
    }

    /**
     * Parses an OSRM GeoJSON route response into a polyline anchored at [from] and [to], or
     * returns null when no applicable road route exists (non-Ok code, empty geometry, or road
     * endpoints snapped farther than [MAX_ROAD_SNAP_METERS] from either pin).
     */
    fun parseOsrmRoute(body: String, from: GeoPoint, to: GeoPoint): List<GeoPoint>? {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (!root.optString("code", "").equals("Ok", ignoreCase = true)) return null
        val routes = root.optJSONArray("routes") ?: return null
        if (routes.length() == 0) return null
        val geometry = routes.optJSONObject(0)?.optJSONObject("geometry") ?: return null
        val coords = geometry.optJSONArray("coordinates") ?: return null
        if (coords.length() < 2) return null

        val raw = ArrayList<GeoPoint>(coords.length() + 2)
        for (i in 0 until coords.length()) {
            val pair = coords.optJSONArray(i) ?: continue
            if (pair.length() < 2) continue
            val lon = pair.optDouble(0, Double.NaN)
            val lat = pair.optDouble(1, Double.NaN)
            val pt = GeoPoint(lat, lon)
            if (pt.isValid()) raw.add(pt)
        }
        if (raw.size < 2) return null

        // If the nearest routable road is far away (e.g. ocean or backcountry), keep a straight line.
        if (from.distanceTo(raw.first()) > MAX_ROAD_SNAP_METERS) return null
        if (to.distanceTo(raw.last()) > MAX_ROAD_SNAP_METERS) return null

        val anchored = ArrayList<GeoPoint>(raw.size + 2)
        if (from.distanceTo(raw.first()) > 5.0) anchored.add(from)
        anchored.addAll(raw)
        if (to.distanceTo(raw.last()) > 5.0) anchored.add(to)
        return anchored
    }

    /**
     * Returns the point halfway along [points] by geographic arc length, so tappable trail-leg
     * badges sit directly on curved roads instead of floating off in empty space.
     */
    fun midpointOf(points: List<GeoPoint>): GeoPoint {
        if (points.isEmpty()) return GeoPoint(0.0, 0.0)
        if (points.size == 1) return points.first()
        var total = 0.0
        val lengths = DoubleArray(points.size - 1)
        for (i in 0 until points.size - 1) {
            val d = points[i].distanceTo(points[i + 1])
            lengths[i] = d
            total += d
        }
        if (total <= 1e-6) {
            val a = points.first()
            val b = points.last()
            return GeoPoint((a.latitude + b.latitude) / 2.0, (a.longitude + b.longitude) / 2.0)
        }
        val half = total / 2.0
        var walked = 0.0
        for (i in lengths.indices) {
            val seg = lengths[i]
            if (walked + seg >= half && seg > 1e-6) {
                val t = ((half - walked) / seg).coerceIn(0.0, 1.0)
                val a = points[i]
                val b = points[i + 1]
                return GeoPoint(
                    latitude = a.latitude + (b.latitude - a.latitude) * t,
                    longitude = a.longitude + (b.longitude - a.longitude) * t
                )
            }
            walked += seg
        }
        return points[points.size / 2]
    }

    /** Returns a cached polyline if already resolved, or null if not fetched yet. */
    fun cached(from: GeoPoint, to: GeoPoint): List<GeoPoint>? = cache[keyFor(from, to)]

    /**
     * Fetches a road-following polyline between [from] and [to], falling back to a direct
     * two-point line whenever routing is not applicable or unavailable.
     */
    suspend fun routeBetween(from: GeoPoint, to: GeoPoint): List<GeoPoint> {
        val straight = listOf(from, to)
        if (!from.isValid() || !to.isValid()) return straight
        val directMeters = from.distanceTo(to)
        if (directMeters < MIN_ROUTE_DISTANCE_METERS || directMeters > MAX_ROUTE_DISTANCE_METERS) {
            return straight
        }
        val key = keyFor(from, to)
        cache[key]?.let { return it }

        val resolved = withContext(Dispatchers.IO) {
            try {
                val response = httpRequest(
                    address = osrmUrl(from, to),
                    headers = mapOf("User-Agent" to USER_AGENT),
                    connectTimeoutMs = 6_000,
                    readTimeoutMs = 6_000,
                    transport = TransportRule.HTTPS
                )
                if (response.code in 200..299 && !response.isRedirect) {
                    parseOsrmRoute(response.body, from, to)
                } else {
                    null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        } ?: return straight

        if (cache.size >= MAX_CACHE_ENTRIES) {
            cache.clear()
        }
        cache[key] = resolved
        return resolved
    }
}
