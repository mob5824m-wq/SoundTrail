package mob5824.soundtrail.app.ui

import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import mob5824.soundtrail.app.integrations.TransportRule
import mob5824.soundtrail.app.integrations.httpRequest
import mob5824.soundtrail.app.integrations.httpRequestBytes
import java.net.URI
import java.util.Locale

/** Slippy-map vector tile coordinates (`z` clamped to provider zoom range, `x` wrapped). */
internal data class TileCoord(val z: Int, val x: Int, val y: Int) {
    /** Parent tile one zoom level out, or null at zoom 0. */
    fun parent(): TileCoord? = if (z <= 0) null else TileCoord(z - 1, x ushr 1, y ushr 1)

    companion object {
        fun normalized(z: Int, x: Int, y: Int): TileCoord? {
            if (z < 0 || z > 22) return null
            val side = 1 shl z
            if (y < 0 || y >= side) return null
            val wrappedX = ((x % side) + side) % side
            return TileCoord(z, wrappedX, y)
        }
    }
}

/**
 * Drawable vector map feature categories, ordered back-to-front so painter's order places
 * water and parks beneath buildings, borders, railways, and roads.
 */
internal enum class VectorFeatureKind(val isArea: Boolean) {
    WATER_AREA(true),
    PARK(true),
    WATERWAY(false),
    BUILDING(true),
    BOUNDARY(false),
    RAILWAY(false),
    ROAD_MINOR(false),
    ROAD_RESIDENTIAL(false),
    ROAD_TERTIARY(false),
    ROAD_SECONDARY(false),
    ROAD_PRIMARY(false),
    ROAD_MOTORWAY(false)
}

/**
 * One decoded vector geometry in tile-local integer coordinates (`0..extent`).
 *
 * Each entry in [rings] is a packed `[x0, y0, x1, y1, ...]` coordinate array — for polygons,
 * multiple rings represent exterior + interior (hole) contours; for polylines, multiple rings
 * represent multi-linestring segments. Keeping coordinates in tile space avoids trig
 * reprojection on every Compose draw frame.
 */
internal class VectorShape(
    val kind: VectorFeatureKind,
    val rings: List<IntArray>
)

/** Label prominence, ordered highest-priority first for screen-space collision avoidance. */
internal enum class LabelRank {
    COUNTRY,
    STATE,
    CITY,
    TOWN,
    SUBURB,
    NEIGHBOURHOOD,
    WATER
}

/** One place or water label positioned in tile-local coordinates (`0..extent`). */
internal data class VectorLabel(
    val name: String,
    val rank: LabelRank,
    val x: Int,
    val y: Int,
    val priority: Int = 50
)

/** Decoded vector tile ready to draw directly onto a Compose Canvas. */
internal data class VectorTile(
    val coord: TileCoord,
    val extent: Int,
    val shapes: List<VectorShape>,
    val labels: List<VectorLabel>,
    val providerName: String = VectorTileMap.PRIMARY_PROVIDER.name
)

/** A public, free-software, no-API-key vector tile source described by its TileJSON endpoint. */
internal data class VectorTileProvider(
    val name: String,
    val tileJsonUrl: String,
    val attribution: String
)

internal sealed class VectorTileFetchResult {
    data class Success(val tile: VectorTile) : VectorTileFetchResult()
    data class Failed(val reason: String) : VectorTileFetchResult()
}

/**
 * Pure-Kotlin Mapbox Vector Tile (MVT 2.1) client and protobuf decoder for [PinMapView].
 *
 * Uses **OpenFreeMap** (`https://tiles.openfreemap.org/planet`, MIT, no API key, no rate limits)
 * as the primary source and **VersaTiles** (`https://tiles.versatiles.org`, CC0/MIT, no API key)
 * as an automatic fallback. Every request passes through [httpRequest] / [httpRequestBytes] under
 * [TransportRule.HTTPS] (no redirects, system trust store, zero logging). Only public `{z}/{x}/{y}`
 * tile coordinates are requested — pin coordinates stay strictly on-device.
 */
internal object VectorTileMap {
    const val USER_AGENT = "Soundtrail/1.0 (https://github.com/mob5824m-wq/SoundTrail)"

    /** Maximum native zoom of OpenFreeMap and VersaTiles planet tiles; higher zooms overzoom cleanly. */
    const val MAX_TILE_ZOOM = 14
    const val MIN_TILE_ZOOM = 0

    val PRIMARY_PROVIDER = VectorTileProvider(
        name = "OpenFreeMap",
        tileJsonUrl = "https://tiles.openfreemap.org/planet",
        attribution = "© OpenStreetMap · OpenFreeMap"
    )

    val FALLBACK_PROVIDER = VectorTileProvider(
        name = "VersaTiles",
        tileJsonUrl = "https://tiles.versatiles.org/tiles/osm/tiles.json",
        attribution = "© OpenStreetMap · VersaTiles"
    )

    val PROVIDERS: List<VectorTileProvider> = listOf(PRIMARY_PROVIDER, FALLBACK_PROVIDER)

    private const val TILE_JSON_TTL_MS = 30 * 60 * 1000L
    private const val MAX_TILE_BYTES = 4 * 1024 * 1024

    private data class ResolvedTemplate(
        val template: String,
        val minZoom: Int,
        val maxZoom: Int,
        val resolvedAtMs: Long
    )

    private val templateLock = Any()
    private val resolvedTemplates = HashMap<String, ResolvedTemplate>()

    @Volatile
    private var preferredProviderIndex: Int = 0

    /** Attribution text for whichever provider is currently active. */
    fun activeAttribution(): String =
        PROVIDERS[preferredProviderIndex.coerceIn(0, PROVIDERS.lastIndex)].attribution

    /** Returns [PROVIDERS] rotated so the most recently healthy provider is tried first. */
    internal fun orderedProviders(startIndex: Int = preferredProviderIndex): List<Pair<Int, VectorTileProvider>> {
        val count = PROVIDERS.size
        val start = ((startIndex % count) + count) % count
        return List(count) { offset ->
            val idx = (start + offset) % count
            idx to PROVIDERS[idx]
        }
    }

    /**
     * Parses a TileJSON document and returns the normalized HTTPS `{z}/{x}/{y}` tile URL template
     * alongside its `(minZoom, maxZoom)` range, resolving relative paths against [tileJsonUrl].
     */
    internal fun parseTileJson(body: String, tileJsonUrl: String): Triple<String, Int, Int>? {
        if (body.isBlank()) return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val tiles = root.optJSONArray("tiles") ?: return null
        var rawTemplate: String? = null
        for (i in 0 until tiles.length()) {
            val candidate = tiles.optString(i).trim()
            if (candidate.contains("{z}") && candidate.contains("{x}") && candidate.contains("{y}")) {
                rawTemplate = candidate
                break
            }
        }
        val template = rawTemplate ?: return null
        val absolute = resolveTemplateUrl(template, tileJsonUrl) ?: return null
        if (!absolute.startsWith("https://")) return null
        val minZoom = root.optInt("minzoom", MIN_TILE_ZOOM).coerceIn(0, 22)
        val maxZoom = root.optInt("maxzoom", MAX_TILE_ZOOM).coerceIn(minZoom, 22)
        return Triple(absolute, minZoom, maxZoom)
    }

    /** Resolves a TileJSON tile template (which may be a root-relative path) against [baseUrl]. */
    internal fun resolveTemplateUrl(template: String, baseUrl: String): String? {
        if (template.startsWith("https://")) return template
        if (template.startsWith("http://")) return null
        val base = runCatching { URI(baseUrl) }.getOrNull() ?: return null
        val scheme = base.scheme?.lowercase(Locale.US) ?: return null
        val authority = base.rawAuthority ?: return null
        if (scheme != "https" || authority.isBlank()) return null
        val path = if (template.startsWith("/")) template else "/$template"
        return "https://$authority$path"
    }

    /** Substitutes `{z}`, `{x}`, `{y}` into a validated tile template. */
    internal fun tileUrl(template: String, coord: TileCoord): String =
        template
            .replace("{z}", coord.z.toString())
            .replace("{x}", coord.x.toString())
            .replace("{y}", coord.y.toString())

    /** Fetches and decodes one vector tile, failing over across [PROVIDERS] automatically. */
    suspend fun fetchTile(coord: TileCoord): VectorTileFetchResult {
        var lastError = "Could not load map tiles"
        for ((index, provider) in orderedProviders()) {
            val resolved = resolveProviderTemplate(provider)
            if (resolved == null) {
                lastError = "Could not reach ${provider.name}"
                continue
            }
            val fetchCoord = clampCoord(coord, resolved.minZoom, resolved.maxZoom)
            val url = tileUrl(resolved.template, fetchCoord)
            val response = try {
                httpRequestBytes(
                    address = url,
                    headers = mapOf("User-Agent" to USER_AGENT),
                    connectTimeoutMs = 8_000,
                    readTimeoutMs = 12_000,
                    maxBytes = MAX_TILE_BYTES,
                    transport = TransportRule.HTTPS
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e.message ?: "Could not reach ${provider.name}"
                continue
            }
            if (response.isRedirect) {
                // TileJSON version rotated or unexpected redirect — clear cached template and try fallback.
                clearCachedTemplate(provider)
                lastError = "${provider.name} returned a redirect"
                continue
            }
            if (response.code == 204 || response.code == 404) {
                preferredProviderIndex = index
                return VectorTileFetchResult.Success(
                    VectorTile(
                        coord = fetchCoord,
                        extent = MvtDecoder.DEFAULT_EXTENT,
                        shapes = emptyList(),
                        labels = emptyList(),
                        providerName = provider.name
                    )
                )
            }
            if (response.code != 200) {
                if (response.code == 410) clearCachedTemplate(provider)
                lastError = "${provider.name} returned HTTP ${response.code}"
                continue
            }
            val decoded = MvtDecoder.decode(response.bytes, fetchCoord, provider.name)
            if (decoded == null) {
                lastError = "${provider.name} returned unreadable tile data"
                continue
            }
            preferredProviderIndex = index
            return VectorTileFetchResult.Success(decoded)
        }
        return VectorTileFetchResult.Failed(lastError)
    }

    private fun clampCoord(coord: TileCoord, minZoom: Int, maxZoom: Int): TileCoord {
        var c = coord
        while (c.z > maxZoom) {
            c = c.parent() ?: break
        }
        if (c.z < minZoom) {
            val shift = minZoom - c.z
            c = TileCoord(minZoom, c.x shl shift, c.y shl shift)
        }
        return c
    }

    private suspend fun resolveProviderTemplate(provider: VectorTileProvider): ResolvedTemplate? {
        val now = System.currentTimeMillis()
        synchronized(templateLock) {
            val cached = resolvedTemplates[provider.name]
            if (cached != null && now - cached.resolvedAtMs < TILE_JSON_TTL_MS) {
                return cached
            }
        }
        val response = try {
            httpRequest(
                address = provider.tileJsonUrl,
                method = "GET",
                headers = mapOf("User-Agent" to USER_AGENT),
                connectTimeoutMs = 8_000,
                readTimeoutMs = 10_000,
                transport = TransportRule.HTTPS
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        if (response.isRedirect || response.code != 200) return null
        val parsed = parseTileJson(response.body, provider.tileJsonUrl) ?: return null
        val resolved = ResolvedTemplate(
            template = parsed.first,
            minZoom = parsed.second,
            maxZoom = parsed.third,
            resolvedAtMs = now
        )
        synchronized(templateLock) {
            resolvedTemplates[provider.name] = resolved
        }
        return resolved
    }

    private fun clearCachedTemplate(provider: VectorTileProvider) {
        synchronized(templateLock) {
            resolvedTemplates.remove(provider.name)
        }
    }
}

/**
 * Zero-dependency Mapbox Vector Tile (MVT 2.1) protobuf & geometry decoder.
 *
 * Supports both OpenMapTiles (OpenFreeMap) and Shortbread (VersaTiles) layer schemas while
 * skipping unused layers (addresses, POIs, housenumbers) before decoding their features so
 * dense downtown tiles decode in a few milliseconds with minimal allocation.
 */
internal object MvtDecoder {
    const val DEFAULT_EXTENT = 4096

    private const val GEOM_POINT = 1
    private const val GEOM_LINESTRING = 2
    private const val GEOM_POLYGON = 3

    private const val CMD_MOVE_TO = 1
    private const val CMD_LINE_TO = 2
    private const val CMD_CLOSE_PATH = 7

    private const val MAX_SHAPES_PER_TILE = 3_500
    private const val MAX_LABELS_PER_TILE = 80
    private const val MAX_CMD_COUNT = 65_536

    private val RENDERED_LAYERS = setOf(
        // OpenMapTiles (OpenFreeMap)
        "water", "waterway", "park", "landcover", "landuse",
        "building", "boundary", "transportation", "place", "water_name",
        // Shortbread (VersaTiles)
        "water_polygons", "water_lines", "land", "buildings",
        "boundaries", "streets", "place_labels", "water_polygons_labels"
    )

    private val GREEN_CLASSES = setOf(
        "wood", "forest", "grass", "park", "garden", "meadow",
        "recreation_ground", "nature_reserve", "national_park", "pitch",
        "cemetery", "wetland", "heath", "scrub", "village_green", "allotments"
    )

    /** Decodes raw (already gunzipped) MVT protobuf bytes into a drawable [VectorTile]. */
    fun decode(
        data: ByteArray,
        coord: TileCoord,
        providerName: String = VectorTileMap.PRIMARY_PROVIDER.name
    ): VectorTile? {
        if (data.isEmpty()) {
            return VectorTile(coord, DEFAULT_EXTENT, emptyList(), emptyList(), providerName)
        }
        val shapes = ArrayList<VectorShape>(256)
        val labels = ArrayList<VectorLabel>(24)
        var tileExtent = DEFAULT_EXTENT
        var sawLayer = false

        val reader = ProtoReader(data, 0, data.size)
        while (reader.hasRemaining()) {
            val tag = reader.readVarint32()
            if (tag <= 0) return null
            val fieldNumber = tag ushr 3
            val wireType = tag and 0x7
            if (fieldNumber == 3 && wireType == 2) {
                val len = reader.readVarint32()
                if (len < 0 || reader.pos + len > reader.end) return null
                val layerStart = reader.pos
                val layerEnd = layerStart + len
                reader.pos = layerEnd
                sawLayer = true
                val layerExtent = decodeLayer(data, layerStart, layerEnd, coord.z, shapes, labels)
                if (layerExtent > 0) tileExtent = layerExtent
            } else {
                if (!reader.skipField(wireType)) return null
            }
        }
        if (!sawLayer) return null
        shapes.sortBy { it.kind.ordinal }
        labels.sortWith(compareBy<VectorLabel> { it.rank.ordinal }.thenBy { it.priority })
        return VectorTile(
            coord = coord,
            extent = tileExtent,
            shapes = shapes,
            labels = labels,
            providerName = providerName
        )
    }

    private fun decodeLayer(
        data: ByteArray,
        start: Int,
        end: Int,
        zoom: Int,
        shapes: MutableList<VectorShape>,
        labels: MutableList<VectorLabel>
    ): Int {
        var name = ""
        var extent = DEFAULT_EXTENT
        val keys = ArrayList<String>()
        val values = ArrayList<Any?>()
        val featureStarts = IntArrayList()
        val featureEnds = IntArrayList()

        val reader = ProtoReader(data, start, end)
        while (reader.hasRemaining()) {
            val tag = reader.readVarint32()
            if (tag <= 0) break
            val fieldNumber = tag ushr 3
            val wireType = tag and 0x7
            when {
                fieldNumber == 1 && wireType == 2 -> {
                    name = reader.readString() ?: break
                }
                fieldNumber == 2 && wireType == 2 -> {
                    val len = reader.readVarint32()
                    if (len < 0 || reader.pos + len > reader.end) break
                    featureStarts.add(reader.pos)
                    featureEnds.add(reader.pos + len)
                    reader.pos += len
                }
                fieldNumber == 3 && wireType == 2 -> {
                    keys.add(reader.readString() ?: break)
                }
                fieldNumber == 4 && wireType == 2 -> {
                    val len = reader.readVarint32()
                    if (len < 0 || reader.pos + len > reader.end) break
                    values.add(decodeValue(data, reader.pos, reader.pos + len))
                    reader.pos += len
                }
                fieldNumber == 5 && wireType == 0 -> {
                    val parsed = reader.readVarint32()
                    if (parsed > 0) extent = parsed
                }
                else -> {
                    if (!reader.skipField(wireType)) break
                }
            }
        }

        if (name !in RENDERED_LAYERS) return 0

        val isLabelLayer = name == "place" || name == "place_labels" ||
            name == "water_name" || name == "water_polygons_labels"

        for (i in 0 until featureStarts.size) {
            if (isLabelLayer) {
                if (labels.size >= MAX_LABELS_PER_TILE) break
            } else {
                if (shapes.size >= MAX_SHAPES_PER_TILE) break
            }
            decodeFeature(
                data = data,
                start = featureStarts.get(i),
                end = featureEnds.get(i),
                layerName = name,
                zoom = zoom,
                keys = keys,
                values = values,
                isLabelLayer = isLabelLayer,
                shapes = shapes,
                labels = labels
            )
        }
        return extent
    }

    private fun decodeValue(data: ByteArray, start: Int, end: Int): Any? {
        val reader = ProtoReader(data, start, end)
        while (reader.hasRemaining()) {
            val tag = reader.readVarint32()
            if (tag <= 0) break
            val fieldNumber = tag ushr 3
            val wireType = tag and 0x7
            when {
                fieldNumber == 1 && wireType == 2 -> return reader.readString()
                fieldNumber == 4 && wireType == 0 -> return reader.readVarint64()
                fieldNumber == 5 && wireType == 0 -> return reader.readVarint64()
                fieldNumber == 6 && wireType == 0 -> return zigzag64(reader.readVarint64())
                fieldNumber == 7 && wireType == 0 -> return reader.readVarint64() != 0L
                else -> if (!reader.skipField(wireType)) break
            }
        }
        return null
    }

    private fun decodeFeature(
        data: ByteArray,
        start: Int,
        end: Int,
        layerName: String,
        zoom: Int,
        keys: List<String>,
        values: List<Any?>,
        isLabelLayer: Boolean,
        shapes: MutableList<VectorShape>,
        labels: MutableList<VectorLabel>
    ) {
        var geomType = 0
        var tagsStart = -1
        var tagsEnd = -1
        var geomStart = -1
        var geomEnd = -1

        val reader = ProtoReader(data, start, end)
        while (reader.hasRemaining()) {
            val tag = reader.readVarint32()
            if (tag <= 0) return
            val fieldNumber = tag ushr 3
            val wireType = tag and 0x7
            when {
                fieldNumber == 2 && wireType == 2 -> {
                    val len = reader.readVarint32()
                    if (len < 0 || reader.pos + len > reader.end) return
                    tagsStart = reader.pos
                    tagsEnd = reader.pos + len
                    reader.pos = tagsEnd
                }
                fieldNumber == 3 && wireType == 0 -> {
                    geomType = reader.readVarint32()
                }
                fieldNumber == 4 && wireType == 2 -> {
                    val len = reader.readVarint32()
                    if (len < 0 || reader.pos + len > reader.end) return
                    geomStart = reader.pos
                    geomEnd = reader.pos + len
                    reader.pos = geomEnd
                }
                else -> if (!reader.skipField(wireType)) return
            }
        }

        if (geomStart < 0 || geomEnd <= geomStart) return
        if (isLabelLayer && geomType != GEOM_POINT) return
        if (!isLabelLayer && geomType != GEOM_LINESTRING && geomType != GEOM_POLYGON) return

        // Extract only the small set of tag attributes we render.
        var cls = ""
        var subclass = ""
        var kind = ""
        var nameDefault = ""
        var nameEn = ""
        var adminLevel = 0
        var rank = -1
        var population = 0L
        var maritime = false
        var rail = false

        if (tagsStart >= 0 && tagsEnd > tagsStart) {
            val tagReader = ProtoReader(data, tagsStart, tagsEnd)
            while (tagReader.hasRemaining()) {
                val keyIdx = tagReader.readVarint32()
                if (!tagReader.hasRemaining()) break
                val valIdx = tagReader.readVarint32()
                if (keyIdx !in keys.indices || valIdx !in values.indices) continue
                val value = values[valIdx] ?: continue
                when (keys[keyIdx]) {
                    "class" -> if (value is String) cls = value
                    "subclass" -> if (value is String) subclass = value
                    "kind" -> if (value is String) kind = value
                    "name" -> if (value is String) nameDefault = value
                    "name:en", "name_en" -> if (value is String) nameEn = value
                    "admin_level" -> if (value is Number) adminLevel = value.toInt()
                    "rank" -> if (value is Number) rank = value.toInt()
                    "population" -> if (value is Number) population = value.toLong()
                    "maritime" -> maritime = value == true || (value is Number && value.toInt() != 0)
                    "rail" -> rail = value == true || (value is Number && value.toInt() != 0)
                }
            }
        }

        if (isLabelLayer) {
            val displayName = nameEn.trim().ifEmpty { nameDefault.trim() }
            if (displayName.isEmpty()) return
            val labelRank = classifyLabel(layerName, cls.ifEmpty { kind }, zoom) ?: return
            val pt = decodeFirstPoint(data, geomStart, geomEnd) ?: return
            val priority = when {
                rank >= 0 -> rank
                population > 0L -> (50 - (population / 100_000L).coerceAtMost(49L)).toInt()
                else -> 50
            }
            labels.add(
                VectorLabel(
                    name = displayName.take(40),
                    rank = labelRank,
                    x = pt.first,
                    y = pt.second,
                    priority = priority
                )
            )
            return
        }

        val featureKind = classifyShape(
            layerName = layerName,
            geomType = geomType,
            cls = cls,
            subclass = subclass,
            kind = kind,
            adminLevel = adminLevel,
            maritime = maritime,
            rail = rail
        ) ?: return

        val rings = decodePaths(data, geomStart, geomEnd, isPolygon = geomType == GEOM_POLYGON)
        if (rings.isNotEmpty()) {
            shapes.add(VectorShape(featureKind, rings))
        }
    }

    internal fun classifyShape(
        layerName: String,
        geomType: Int,
        cls: String,
        subclass: String,
        kind: String,
        adminLevel: Int,
        maritime: Boolean,
        rail: Boolean
    ): VectorFeatureKind? = when (layerName) {
        "water", "water_polygons" ->
            if (geomType == GEOM_POLYGON) VectorFeatureKind.WATER_AREA else null
        "waterway", "water_lines" ->
            if (geomType == GEOM_LINESTRING) VectorFeatureKind.WATERWAY else null
        "park" ->
            if (geomType == GEOM_POLYGON) VectorFeatureKind.PARK else null
        "landcover", "landuse", "land" -> {
            if (geomType != GEOM_POLYGON) null
            else if (cls in GREEN_CLASSES || subclass in GREEN_CLASSES || kind in GREEN_CLASSES) {
                VectorFeatureKind.PARK
            } else {
                null
            }
        }
        "building", "buildings" ->
            if (geomType == GEOM_POLYGON) VectorFeatureKind.BUILDING else null
        "boundary", "boundaries" -> {
            if (geomType == GEOM_LINESTRING && !maritime && adminLevel in 2..4) {
                VectorFeatureKind.BOUNDARY
            } else {
                null
            }
        }
        "transportation", "streets" -> {
            if (geomType != GEOM_LINESTRING) null
            else classifyRoad(cls.ifEmpty { kind }, subclass, rail)
        }
        else -> null
    }

    private fun classifyRoad(primary: String, subclass: String, rail: Boolean): VectorFeatureKind? {
        if (rail) return VectorFeatureKind.RAILWAY
        return when (primary) {
            "rail", "transit", "light_rail", "subway", "tram", "narrow_gauge", "funicular" ->
                VectorFeatureKind.RAILWAY
            "motorway", "trunk", "motorway_link", "trunk_link" ->
                VectorFeatureKind.ROAD_MOTORWAY
            "primary", "primary_link" ->
                VectorFeatureKind.ROAD_PRIMARY
            "secondary", "secondary_link" ->
                VectorFeatureKind.ROAD_SECONDARY
            "tertiary", "tertiary_link" ->
                VectorFeatureKind.ROAD_TERTIARY
            "minor", "residential", "unclassified", "living_street", "service", "street" ->
                VectorFeatureKind.ROAD_RESIDENTIAL
            "path", "track", "footway", "cycleway", "pedestrian", "steps" ->
                if (subclass == "rail") VectorFeatureKind.RAILWAY else VectorFeatureKind.ROAD_MINOR
            else -> null
        }
    }

    internal fun classifyLabel(layerName: String, cls: String, zoom: Int): LabelRank? = when (layerName) {
        "water_name", "water_polygons_labels" -> when (cls) {
            "ocean", "sea", "lake", "water", "" -> if (zoom >= 11 || cls == "ocean" || cls == "sea" || cls == "lake") LabelRank.WATER else null
            else -> null
        }
        "place", "place_labels" -> when (cls) {
            "country", "continent" -> LabelRank.COUNTRY
            "state", "province" -> LabelRank.STATE
            "city", "capital", "state_capital" -> LabelRank.CITY
            "town" -> LabelRank.TOWN
            "suburb", "quarter", "village" -> LabelRank.SUBURB
            "neighbourhood", "hamlet" -> LabelRank.NEIGHBOURHOOD
            else -> null
        }
        else -> null
    }

    private fun decodeFirstPoint(data: ByteArray, start: Int, end: Int): Pair<Int, Int>? {
        val reader = ProtoReader(data, start, end)
        var cx = 0
        var cy = 0
        while (reader.hasRemaining()) {
            val cmdInt = reader.readVarint32()
            val cmdId = cmdInt and 0x7
            val count = cmdInt ushr 3
            if (count <= 0 || count > MAX_CMD_COUNT) return null
            if (cmdId == CMD_MOVE_TO) {
                if (!reader.hasRemaining()) return null
                cx += zigzag32(reader.readVarint32())
                if (!reader.hasRemaining()) return null
                cy += zigzag32(reader.readVarint32())
                return cx to cy
            }
            return null
        }
        return null
    }

    private fun decodePaths(
        data: ByteArray,
        start: Int,
        end: Int,
        isPolygon: Boolean
    ): List<IntArray> {
        val reader = ProtoReader(data, start, end)
        val rings = ArrayList<IntArray>(2)
        val current = IntArrayList()
        val minCoords = if (isPolygon) 6 else 4 // 3 vertices for polygon, 2 for line
        var cx = 0
        var cy = 0

        fun flushCurrent() {
            if (current.size >= minCoords) {
                rings.add(current.toIntArray())
            }
            current.clear()
        }

        while (reader.hasRemaining()) {
            val cmdInt = reader.readVarint32()
            val cmdId = cmdInt and 0x7
            val count = cmdInt ushr 3
            if (count <= 0 || count > MAX_CMD_COUNT) break
            when (cmdId) {
                CMD_MOVE_TO -> {
                    flushCurrent()
                    for (i in 0 until count) {
                        if (!reader.hasRemaining()) break
                        cx += zigzag32(reader.readVarint32())
                        if (!reader.hasRemaining()) break
                        cy += zigzag32(reader.readVarint32())
                        current.add(cx)
                        current.add(cy)
                    }
                }
                CMD_LINE_TO -> {
                    for (i in 0 until count) {
                        if (!reader.hasRemaining()) break
                        cx += zigzag32(reader.readVarint32())
                        if (!reader.hasRemaining()) break
                        cy += zigzag32(reader.readVarint32())
                        current.add(cx)
                        current.add(cy)
                    }
                }
                CMD_CLOSE_PATH -> {
                    flushCurrent()
                }
                else -> break
            }
        }
        flushCurrent()
        return rings
    }

    internal fun zigzag32(n: Int): Int = (n ushr 1) xor -(n and 1)
    internal fun zigzag64(n: Long): Long = (n ushr 1) xor -(n and 1L)

    /** Minimal bounds-checked protobuf wire reader with zero allocations. */
    private class ProtoReader(val data: ByteArray, start: Int, val end: Int) {
        var pos: Int = start

        fun hasRemaining(): Boolean = pos < end

        fun readVarint32(): Int {
            var shift = 0
            var result = 0
            while (pos < end && shift < 35) {
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F) shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return -1
        }

        fun readVarint64(): Long {
            var shift = 0
            var result = 0L
            while (pos < end && shift < 70) {
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return 0L
        }

        fun readString(): String? {
            val len = readVarint32()
            if (len < 0 || pos + len > end) return null
            val out = String(data, pos, len, Charsets.UTF_8)
            pos += len
            return out
        }

        fun skipField(wireType: Int): Boolean {
            return when (wireType) {
                0 -> {
                    while (pos < end) {
                        if ((data[pos++].toInt() and 0x80) == 0) return true
                    }
                    false
                }
                1 -> {
                    if (pos + 8 > end) false else {
                        pos += 8
                        true
                    }
                }
                2 -> {
                    val len = readVarint32()
                    if (len < 0 || pos + len > end) false else {
                        pos += len
                        true
                    }
                }
                5 -> {
                    if (pos + 4 > end) false else {
                        pos += 4
                        true
                    }
                }
                else -> false
            }
        }
    }

    /** Lightweight growable primitive Int array to avoid boxing millions of tile coordinates. */
    private class IntArrayList(initialCapacity: Int = 32) {
        private var buf = IntArray(initialCapacity)
        var size: Int = 0
            private set

        fun add(value: Int) {
            if (size == buf.size) {
                buf = buf.copyOf(buf.size * 2)
            }
            buf[size++] = value
        }

        fun get(index: Int): Int = buf[index]

        fun clear() {
            size = 0
        }

        fun toIntArray(): IntArray = buf.copyOf(size)
    }
}

/**
 * Bounded in-memory LRU cache of decoded [VectorTile]s.
 *
 * When a zoomed-in tile is still downloading, [findBest] walks up to 3 parent zoom levels so
 * [PinMapView] scales the already-cached ancestor smoothly instead of flashing blank.
 */
internal class VectorTileCache(private val maxEntries: Int = 64) {
    private val tiles = object : LinkedHashMap<TileCoord, VectorTile>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TileCoord, VectorTile>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(coord: TileCoord): VectorTile? = tiles[coord]

    @Synchronized
    fun put(tile: VectorTile) {
        tiles[tile.coord] = tile
    }

    /** Exact cached tile if present, else nearest cached ancestor up to [maxAncestorSteps] zooms out. */
    @Synchronized
    fun findBest(coord: TileCoord, maxAncestorSteps: Int = 3): VectorTile? {
        tiles[coord]?.let { return it }
        var parent = coord.parent()
        var steps = 0
        while (parent != null && steps < maxAncestorSteps) {
            tiles[parent]?.let { return it }
            parent = parent.parent()
            steps++
        }
        return null
    }

    @Synchronized
    fun size(): Int = tiles.size
}
