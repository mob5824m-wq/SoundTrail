package tech.egrie.soundtrail.ui

import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import tech.egrie.soundtrail.data.GeoPoint
import tech.egrie.soundtrail.integrations.TransportRule
import tech.egrie.soundtrail.integrations.form
import tech.egrie.soundtrail.integrations.httpRequest
import java.util.Locale

/** Geographic bounding box in WGS84 degrees, matching Overpass QL's `(south,west,north,east)` order. */
internal data class OverpassBounds(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double
) {
    val latSpan: Double get() = (north - south).coerceAtLeast(0.0)
    val lonSpan: Double get() = (east - west).coerceAtLeast(0.0)

    val isValid: Boolean
        get() = south.isFinite() && west.isFinite() && north.isFinite() && east.isFinite() &&
            south < north && west < east &&
            south >= -MapMath.MAX_LATITUDE && north <= MapMath.MAX_LATITUDE &&
            west >= -180.0 && east <= 180.0

    fun contains(other: OverpassBounds): Boolean =
        south <= other.south && north >= other.north && west <= other.west && east >= other.east

    fun intersects(other: OverpassBounds): Boolean =
        north >= other.south && south <= other.north && east >= other.west && west <= other.east

    /**
     * Expands around the centre so small pans stay inside the cached snapshot without
     * firing another query, while staying within the tier's span caps and world edges.
     */
    fun padded(
        factor: Double = 1.35,
        maxLatSpan: Double = Double.POSITIVE_INFINITY,
        maxLonSpan: Double = Double.POSITIVE_INFINITY
    ): OverpassBounds {
        val midLat = (south + north) / 2.0
        val midLon = (west + east) / 2.0
        val halfLat = (latSpan * factor / 2.0).coerceAtMost(maxLatSpan / 2.0)
        val halfLon = (lonSpan * factor / 2.0).coerceAtMost(maxLonSpan / 2.0)
        return OverpassBounds(
            south = (midLat - halfLat).coerceIn(-MapMath.MAX_LATITUDE, MapMath.MAX_LATITUDE),
            west = (midLon - halfLon).coerceIn(-180.0, 180.0),
            north = (midLat + halfLat).coerceIn(-MapMath.MAX_LATITUDE, MapMath.MAX_LATITUDE),
            east = (midLon + halfLon).coerceIn(-180.0, 180.0)
        )
    }
}

/**
 * Zoom-adaptive Overpass detail tiers.
 *
 * Asking Overpass for residential streets or buildings across a whole province would time out
 * and violate the public server's fair-use limits, so each zoom band requests only the feature
 * classes readable at that scale and enforces an upper bound on the queried degree span.
 */
internal enum class OverpassDetail(
    val level: Int,
    val maxLatSpan: Double,
    val maxLonSpan: Double
) {
    OVERVIEW(1, maxLatSpan = 28.0, maxLonSpan = 35.0),
    REGIONAL(2, maxLatSpan = 4.5, maxLonSpan = 4.5),
    CITY(3, maxLatSpan = 0.85, maxLonSpan = 0.85),
    STREET(4, maxLatSpan = 0.20, maxLonSpan = 0.20),
    BUILDING(5, maxLatSpan = 0.06, maxLonSpan = 0.06)
}

/**
 * Drawable OpenStreetMap way categories, ordered back-to-front so painter's order places
 * parks and water beneath roads, and major roads above minor ones.
 */
internal enum class MapFeatureKind(val isArea: Boolean) {
    PARK(true),
    WATER_AREA(true),
    WATERWAY(false),
    BUILDING(true),
    RAILWAY(false),
    ROAD_MINOR(false),
    ROAD_RESIDENTIAL(false),
    ROAD_TERTIARY(false),
    ROAD_SECONDARY(false),
    ROAD_PRIMARY(false),
    ROAD_MOTORWAY(false)
}

/** One parsed OpenStreetMap way with precomputed bounds for fast viewport culling. */
internal data class MapWay(
    val id: Long,
    val kind: MapFeatureKind,
    val closed: Boolean,
    val points: List<GeoPoint>,
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double,
    val name: String = ""
) {
    fun intersects(bounds: OverpassBounds): Boolean =
        maxLat >= bounds.south && minLat <= bounds.north &&
            maxLon >= bounds.west && minLon <= bounds.east
}

/** Place label prominence, ordered highest-priority first for label collision avoidance. */
internal enum class PlaceRank { CITY, TOWN, SUBURB, NEIGHBOURHOOD }

internal data class MapPlace(
    val id: Long,
    val name: String,
    val rank: PlaceRank,
    val point: GeoPoint
)

internal data class OverpassSnapshot(
    val bounds: OverpassBounds,
    val detail: OverpassDetail,
    val ways: List<MapWay>,
    val places: List<MapPlace>
)

internal sealed class OverpassFetchResult {
    data class Success(val snapshot: OverpassSnapshot) : OverpassFetchResult()
    data class RateLimited(val retryAfterSeconds: Int) : OverpassFetchResult()
    data class Failed(val reason: String) : OverpassFetchResult()
}

/**
 * Pure OpenStreetMap Overpass API client, query builder, and JSON parser for [PinMapView].
 *
 * Every network request passes through [httpRequest] under [TransportRule.HTTPS] (no redirects,
 * system trust store, no logging). Only the visible bounding box is sent — never pin coordinates
 * or user identifiers — and responses are held in memory only.
 */
internal object OverpassMap {
    const val ENDPOINT = "https://overpass-api.de/api/interpreter"
    const val USER_AGENT = "Soundtrail/1.0 (https://github.com/mob5824m-wq/SoundTrail)"

    /** Below this zoom the whole continent is visible and Overpass is not queried. */
    const val MIN_QUERY_ZOOM = 6.0

    /** Server-side Overpass response limit (2 MiB) so dense cities stay fast and bounded. */
    private const val MAX_SERVER_BYTES = 2 * 1024 * 1024
    private const val SERVER_TIMEOUT_SECONDS = 15
    private const val MAX_WAYS = 4_000
    private const val MAX_PLACES = 250

    /** Geographic bounds visible inside a [width] x [height] pixel viewport. */
    fun viewportBounds(
        center: GeoPoint,
        zoom: Double,
        width: Double,
        height: Double
    ): OverpassBounds? {
        if (width <= 0.0 || height <= 0.0) return null
        val size = MapMath.worldSize(zoom)
        val centerPx = MapMath.worldPixel(center.latitude, center.longitude, zoom)
        val topY = (centerPx.second - height / 2.0).coerceIn(0.0, size)
        val bottomY = (centerPx.second + height / 2.0).coerceIn(0.0, size)
        val north = MapMath.pointAt(centerPx.first, topY, zoom).latitude
        val south = MapMath.pointAt(centerPx.first, bottomY, zoom).latitude
        val west = ((centerPx.first - width / 2.0) / size * 360.0 - 180.0).coerceIn(-180.0, 180.0)
        val east = ((centerPx.first + width / 2.0) / size * 360.0 - 180.0).coerceIn(-180.0, 180.0)
        val bounds = OverpassBounds(south = south, west = west, north = north, east = east)
        return if (bounds.isValid) bounds else null
    }

    /**
     * Picks the finest detail tier allowed for [zoom] whose degree-span caps fit [bounds].
     * Returns null when the viewport is too wide to query Overpass responsibly.
     */
    fun detailFor(zoom: Double, bounds: OverpassBounds): OverpassDetail? {
        if (zoom < MIN_QUERY_ZOOM || !bounds.isValid) return null
        val desired = when {
            zoom >= 16.0 -> OverpassDetail.BUILDING
            zoom >= 14.0 -> OverpassDetail.STREET
            zoom >= 11.5 -> OverpassDetail.CITY
            zoom >= 9.0 -> OverpassDetail.REGIONAL
            else -> OverpassDetail.OVERVIEW
        }
        val tiers = OverpassDetail.entries.sortedByDescending { it.level }
        for (tier in tiers) {
            if (tier.level > desired.level) continue
            if (bounds.latSpan <= tier.maxLatSpan && bounds.lonSpan <= tier.maxLonSpan) {
                return tier
            }
        }
        return null
    }

    /** Builds a compact, bounded Overpass QL query using `out geom qt;` for inline geometry. */
    fun buildQuery(bounds: OverpassBounds, detail: OverpassDetail): String {
        val bbox = String.format(
            Locale.US,
            "%.5f,%.5f,%.5f,%.5f",
            bounds.south,
            bounds.west,
            bounds.north,
            bounds.east
        )
        val clauses = when (detail) {
            OverpassDetail.OVERVIEW -> {
                if (bounds.latSpan <= 10.0 && bounds.lonSpan <= 14.0) {
                    listOf("""node["place"~"^(city|town)$"];""")
                } else {
                    listOf("""node["place"="city"];""")
                }
            }
            OverpassDetail.REGIONAL -> listOf(
                """way["highway"~"^(motorway|trunk|primary)$"];""",
                """way["waterway"="river"];""",
                """node["place"~"^(city|town)$"];"""
            )
            OverpassDetail.CITY -> listOf(
                """way["natural"="water"];""",
                """way["waterway"~"^(river|canal)$"];""",
                """way["leisure"="park"];""",
                """way["landuse"="forest"];""",
                """way["natural"="wood"];""",
                """way["highway"~"^(motorway|trunk|primary|secondary|tertiary)$"];""",
                """node["place"~"^(city|town|suburb|village)$"];"""
            )
            OverpassDetail.STREET -> listOf(
                """way["natural"="water"];""",
                """way["waterway"~"^(river|canal|stream)$"];""",
                """way["leisure"~"^(park|garden)$"];""",
                """way["landuse"~"^(forest|grass|meadow|recreation_ground)$"];""",
                """way["natural"~"^(wood|grassland)$"];""",
                """way["highway"~"^(motorway|motorway_link|trunk|trunk_link|primary|primary_link|secondary|secondary_link|tertiary|tertiary_link|unclassified|residential|living_street|pedestrian|footway|cycleway|path)$"];""",
                """way["railway"~"^(rail|light_rail|subway|tram)$"];""",
                """node["place"~"^(city|town|suburb|neighbourhood|quarter|village)$"];"""
            )
            OverpassDetail.BUILDING -> listOf(
                """way["natural"="water"];""",
                """way["waterway"~"^(river|canal|stream)$"];""",
                """way["leisure"~"^(park|garden)$"];""",
                """way["landuse"~"^(forest|grass|meadow|recreation_ground)$"];""",
                """way["natural"~"^(wood|grassland)$"];""",
                """way["building"];""",
                """way["highway"~"^(motorway|motorway_link|trunk|trunk_link|primary|primary_link|secondary|secondary_link|tertiary|tertiary_link|unclassified|residential|living_street|service|pedestrian|footway|cycleway|path)$"];""",
                """way["railway"~"^(rail|light_rail|subway|tram)$"];""",
                """node["place"~"^(city|town|suburb|neighbourhood|quarter|village)$"];"""
            )
        }
        return "[out:json][timeout:$SERVER_TIMEOUT_SECONDS][maxsize:$MAX_SERVER_BYTES][bbox:$bbox];(" +
            clauses.joinToString("") +
            ");out geom qt;"
    }

    /** Parses an Overpass JSON response into drawable ways and places, or null if malformed. */
    fun parseResponse(
        body: String,
        bounds: OverpassBounds,
        detail: OverpassDetail
    ): OverpassSnapshot? {
        if (body.isBlank()) return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val elements = root.optJSONArray("elements") ?: return null
        val ways = ArrayList<MapWay>(minOf(elements.length(), 512))
        val places = ArrayList<MapPlace>()
        for (i in 0 until elements.length()) {
            val element = elements.optJSONObject(i) ?: continue
            val type = element.optString("type")
            val id = element.optLong("id", 0L)
            if (id <= 0L) continue
            val tags = element.optJSONObject("tags") ?: continue
            if (type == "node") {
                if (places.size >= MAX_PLACES) continue
                val rank = classifyPlace(tags) ?: continue
                val name = tags.optString("name").trim()
                if (name.isEmpty()) continue
                val lat = element.optDouble("lat", Double.NaN)
                val lon = element.optDouble("lon", Double.NaN)
                val point = GeoPoint(lat, lon)
                if (!point.isValid()) continue
                places.add(MapPlace(id = id, name = name.take(48), rank = rank, point = point))
            } else if (type == "way") {
                if (ways.size >= MAX_WAYS) continue
                val kind = classifyWay(tags) ?: continue
                val geom = element.optJSONArray("geometry") ?: continue
                val minVertices = if (kind.isArea) 3 else 2
                if (geom.length() < minVertices) continue
                val points = ArrayList<GeoPoint>(geom.length())
                var minLat = Double.POSITIVE_INFINITY
                var maxLat = Double.NEGATIVE_INFINITY
                var minLon = Double.POSITIVE_INFINITY
                var maxLon = Double.NEGATIVE_INFINITY
                for (j in 0 until geom.length()) {
                    val vertex = geom.optJSONObject(j) ?: continue
                    val lat = vertex.optDouble("lat", Double.NaN)
                    val lon = vertex.optDouble("lon", Double.NaN)
                    if (!lat.isFinite() || !lon.isFinite()) continue
                    if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) continue
                    points.add(GeoPoint(lat, lon))
                    if (lat < minLat) minLat = lat
                    if (lat > maxLat) maxLat = lat
                    if (lon < minLon) minLon = lon
                    if (lon > maxLon) maxLon = lon
                }
                if (points.size < minVertices) continue
                val first = points.first()
                val last = points.last()
                val closed = kind.isArea ||
                    (points.size >= 4 && first.latitude == last.latitude && first.longitude == last.longitude)
                ways.add(
                    MapWay(
                        id = id,
                        kind = kind,
                        closed = closed,
                        points = points,
                        minLat = minLat,
                        maxLat = maxLat,
                        minLon = minLon,
                        maxLon = maxLon,
                        name = tags.optString("name").trim().take(48)
                    )
                )
            }
        }
        ways.sortBy { it.kind.ordinal }
        places.sortBy { it.rank.ordinal }
        return OverpassSnapshot(bounds = bounds, detail = detail, ways = ways, places = places)
    }

    internal fun classifyWay(tags: JSONObject): MapFeatureKind? {
        val highway = tags.optString("highway")
        if (highway.isNotEmpty()) {
            return when (highway) {
                "motorway", "motorway_link", "trunk", "trunk_link" -> MapFeatureKind.ROAD_MOTORWAY
                "primary", "primary_link" -> MapFeatureKind.ROAD_PRIMARY
                "secondary", "secondary_link" -> MapFeatureKind.ROAD_SECONDARY
                "tertiary", "tertiary_link" -> MapFeatureKind.ROAD_TERTIARY
                "residential", "unclassified", "living_street", "service" -> MapFeatureKind.ROAD_RESIDENTIAL
                "pedestrian", "footway", "cycleway", "path", "track", "steps" -> MapFeatureKind.ROAD_MINOR
                else -> null
            }
        }
        val railway = tags.optString("railway")
        if (railway == "rail" || railway == "light_rail" || railway == "subway" || railway == "tram") {
            return MapFeatureKind.RAILWAY
        }
        val natural = tags.optString("natural")
        val waterway = tags.optString("waterway")
        val landuse = tags.optString("landuse")
        val leisure = tags.optString("leisure")
        if (natural == "water" || waterway == "riverbank" || landuse == "reservoir") {
            return MapFeatureKind.WATER_AREA
        }
        if (waterway == "river" || waterway == "canal" || waterway == "stream") {
            return MapFeatureKind.WATERWAY
        }
        if (leisure == "park" || leisure == "garden" || leisure == "pitch" || leisure == "nature_reserve" ||
            landuse == "forest" || landuse == "grass" || landuse == "meadow" || landuse == "recreation_ground" ||
            natural == "wood" || natural == "grassland" || natural == "heath"
        ) {
            return MapFeatureKind.PARK
        }
        if (tags.optString("building").isNotEmpty()) {
            return MapFeatureKind.BUILDING
        }
        return null
    }

    internal fun classifyPlace(tags: JSONObject): PlaceRank? = when (tags.optString("place")) {
        "city" -> PlaceRank.CITY
        "town" -> PlaceRank.TOWN
        "suburb", "quarter", "village" -> PlaceRank.SUBURB
        "neighbourhood", "hamlet" -> PlaceRank.NEIGHBOURHOOD
        else -> null
    }

    /** Queries `https://overpass-api.de/api/interpreter` through the shared HTTPS transport. */
    suspend fun fetchRegion(
        bounds: OverpassBounds,
        detail: OverpassDetail
    ): OverpassFetchResult {
        val query = buildQuery(bounds, detail)
        val response = try {
            httpRequest(
                address = ENDPOINT,
                method = "POST",
                body = form("data" to query),
                headers = mapOf("User-Agent" to USER_AGENT),
                connectTimeoutMs = 12_000,
                readTimeoutMs = 20_000,
                transport = TransportRule.HTTPS
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return OverpassFetchResult.Failed(e.message ?: "Could not reach Overpass API")
        }
        if (response.isRedirect) {
            return OverpassFetchResult.Failed("Overpass returned an unexpected redirect")
        }
        if (response.code == 429 || response.code == 504) {
            return OverpassFetchResult.RateLimited(response.retryAfterSeconds ?: 15)
        }
        if (response.code != 200) {
            return OverpassFetchResult.Failed("Overpass returned HTTP ${response.code}")
        }
        val parsed = parseResponse(response.body, bounds, detail)
            ?: return OverpassFetchResult.Failed("Overpass returned unreadable map data")
        return OverpassFetchResult.Success(parsed)
    }
}

/**
 * Bounded in-memory cache of Overpass snapshots.
 *
 * Keeps recently viewed regions so panning back or zooming within an already-fetched area
 * draws immediately without contacting Overpass again, and merges overlapping snapshots so
 * the map never flashes blank while a finer tier loads.
 */
internal class OverpassCache(private val maxEntries: Int = 20) {
    private val snapshots = ArrayDeque<OverpassSnapshot>()

    @Synchronized
    fun put(snapshot: OverpassSnapshot) {
        // Drop older snapshots completely superseded by a wider or equal snapshot at the same
        // or coarser detail so memory stays tight when zooming around one neighbourhood.
        val iterator = snapshots.iterator()
        while (iterator.hasNext()) {
            val existing = iterator.next()
            if (existing.detail.level <= snapshot.detail.level && snapshot.bounds.contains(existing.bounds)) {
                iterator.remove()
            }
        }
        snapshots.addLast(snapshot)
        while (snapshots.size > maxEntries) {
            snapshots.removeFirst()
        }
    }

    @Synchronized
    fun isCovered(viewport: OverpassBounds, detail: OverpassDetail): Boolean {
        for (snapshot in snapshots) {
            if (snapshot.detail.level >= detail.level && snapshot.bounds.contains(viewport)) {
                return true
            }
        }
        return false
    }

    @Synchronized
    fun collectWays(viewport: OverpassBounds): List<MapWay> {
        val byId = LinkedHashMap<Long, MapWay>()
        // Walk finest detail first so richer snapshots win on overlapping elements.
        val ordered = snapshots.sortedByDescending { it.detail.level }
        for (snapshot in ordered) {
            if (!snapshot.bounds.intersects(viewport)) continue
            for (way in snapshot.ways) {
                if (!byId.containsKey(way.id) && way.intersects(viewport)) {
                    byId[way.id] = way
                }
            }
        }
        val out = ArrayList<MapWay>(byId.values)
        out.sortBy { it.kind.ordinal }
        return out
    }

    @Synchronized
    fun collectPlaces(viewport: OverpassBounds): List<MapPlace> {
        val byId = LinkedHashMap<Long, MapPlace>()
        val ordered = snapshots.sortedByDescending { it.detail.level }
        for (snapshot in ordered) {
            if (!snapshot.bounds.intersects(viewport)) continue
            for (place in snapshot.places) {
                if (byId.containsKey(place.id)) continue
                val p = place.point
                if (p.latitude in viewport.south..viewport.north &&
                    p.longitude in viewport.west..viewport.east
                ) {
                    byId[place.id] = place
                }
            }
        }
        val out = ArrayList<MapPlace>(byId.values)
        out.sortBy { it.rank.ordinal }
        return out
    }

    @Synchronized
    fun isEmpty(): Boolean = snapshots.isEmpty()
}
