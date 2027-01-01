package mob5824.soundtrail.app.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import mob5824.soundtrail.app.AppState
import mob5824.soundtrail.app.automation.AutomationRule
import mob5824.soundtrail.app.automation.HomePlace
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.data.PinIcon
import mob5824.soundtrail.app.data.SoundTrail
import mob5824.soundtrail.app.data.SoundTrailLogic
import mob5824.soundtrail.app.data.TrailLeg
import mob5824.soundtrail.app.data.TrailLegTrigger
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.integrations.RoadRouter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow

private enum class MapLoadState { IDLE, LOADING, OFFLINE }

/** Dark cartographic accents matched to [Palette] so pins stay the brightest layer. */
private object MapPalette {
    val graticule = Color(0xFF17191E)
    val park = Color(0xFF17261C)
    val waterArea = Color(0xFF12263A)
    val waterway = Color(0xFF1E3E5C)
    val buildingFill = Color(0xFF1C2028)
    val buildingStroke = Color(0xFF282D38)
    val boundary = Color(0xFF343A48)
    val railway = Color(0xFF3B4150)
    val roadMinor = Color(0xFF252932)
    val roadResidential = Color(0xFF313642)
    val roadTertiary = Color(0xFF3E4554)
    val roadSecondary = Color(0xFF4D5668)
    val roadPrimary = Color(0xFF606B80)
    val roadMotorway = Color(0xFF77849E)
    val waterLabel = Color(0xFF90BEEA)
}

/** Visible tile grid at the 512px-equivalent vector zoom level for a viewport. */
private data class VisibleTileGrid(
    val z: Int,
    val slotSize: Double,
    val centerWorldX: Double,
    val centerWorldY: Double,
    val xs: IntRange,
    val ys: IntRange
)

private fun computeVisibleGrid(
    center: GeoPoint,
    zoom: Double,
    width: Double,
    height: Double
): VisibleTileGrid? {
    if (width <= 0.0 || height <= 0.0) return null
    // Vector tiles carry 4096x4096 coordinates (512px-equivalent detail), so stepping one zoom
    // below floor(zoom) matches MapLibre's density and cuts tile requests by 4x on high-DPI phones.
    val tileZ = (floor(zoom).toInt() - 1)
        .coerceIn(VectorTileMap.MIN_TILE_ZOOM, VectorTileMap.MAX_TILE_ZOOM)
    val slotSize = MapMath.TILE_SIZE * 2.0.pow(zoom - tileZ)
    val centerPx = MapMath.worldPixel(center.latitude, center.longitude, zoom)
    val x0 = floor((centerPx.first - width / 2.0) / slotSize).toInt()
    val x1 = floor((centerPx.first + width / 2.0) / slotSize).toInt()
    val maxRow = (1 shl tileZ) - 1
    val y0 = floor((centerPx.second - height / 2.0) / slotSize).toInt().coerceIn(0, maxRow)
    val y1 = floor((centerPx.second + height / 2.0) / slotSize).toInt().coerceIn(0, maxRow)
    return VisibleTileGrid(
        z = tileZ,
        slotSize = slotSize,
        centerWorldX = centerPx.first,
        centerWorldY = centerPx.second,
        xs = x0..x1,
        ys = y0..y1
    )
}

/**
 * An interactive OpenStreetMap map of the user's pins, drawn entirely on-device from
 * free-software vector tiles (OpenFreeMap, with VersaTiles fallback — no API key):
 * oceans, lakes, parks, buildings, borders, railways, roads and place labels are decoded
 * in pure Kotlin and projected directly onto a Compose Canvas, then provider-coloured pin
 * markers, the user's fix, and the selected-pin card are drawn on top.
 *
 * Gestures: drag to pan, pinch or double-tap to zoom (anchored under the finger), tap a
 * marker to select it, tap empty map to deselect, long-press to drop a new pin there.
 * Viewing the map requests only public `{z}/{x}/{y}` vector tiles (and optional OSRM road
 * polylines over HTTPS for pairs of pins connected in a saved Sound Trail), and tiles stay in
 * memory only.
 */
@Composable
internal fun PinMapView(
    pins: List<MusicPin>,
    userLocation: GeoPoint?,
    /** A pin chosen outside the map — a search result, or a row in the list — to open here. */
    focusPin: MusicPin? = null,
    /** Ordered pin ids for an active Sound Trail to draw as a connected route on the map. */
    trailPinIds: List<String> = emptyList(),
    onPlay: (MusicPin) -> Unit,
    onPlayStack: (List<MusicPin>) -> Unit = { list -> list.firstOrNull()?.let(onPlay) },
    onMap: (GeoPoint) -> Unit,
    onDelete: (MusicPin) -> Unit,
    onDropPin: (GeoPoint) -> Unit,
    onDropPinAtNamedPlace: (GeoPoint, String) -> Unit = { pt, _ -> onDropPin(pt) },
    onToggleAutoPlay: ((MusicPin) -> Unit)? = null,
    onEditPin: ((MusicPin) -> Unit)? = null,
    onSharePin: ((MusicPin) -> Unit)? = null,
    /** Full app state when available so tapping the Home house marker opens Home's schedule card. */
    appState: AppState? = null,
    onSaveHomeRule: ((AutomationRule) -> Unit)? = null,
    onDeleteHomeRule: ((String) -> Unit)? = null,
    onPlayPlaylist: ((String) -> Unit)? = null,
    onPlayTrail: ((String) -> Unit)? = null,
    onPlayTrailReversed: ((String) -> Unit)? = null,
    onPlayTrailLeg: ((trailId: String, playlistId: String) -> Unit)? = null,
    onSetBetweenPinsPlaylist: ((fromPinId: String, toPinId: String, playlistId: String) -> Unit)? = null,
    onNotice: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val homePlace: HomePlace? = appState?.homePlace
    val allTrails: List<SoundTrail> = appState?.trails.orEmpty()
    val density = LocalDensity.current
    val clusterRadiusPx = with(density) { 28.dp.toPx().toDouble() }
    var viewSize by remember { mutableStateOf(Size.Zero) }
    var center by remember { mutableStateOf(GeoPoint(0.0, 0.0)) }
    var zoom by remember { mutableStateOf(MapMath.MIN_ZOOM) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var selectedClusterId by remember { mutableStateOf<String?>(null) }
    var selectedHome by remember { mutableStateOf(false) }
    var selectedLeg by remember { mutableStateOf<Pair<SoundTrail, TrailLeg>?>(null) }
    var userMoved by remember { mutableStateOf(false) }
    var mapVersion by remember { mutableIntStateOf(0) }
    var loadState by remember { mutableStateOf(MapLoadState.IDLE) }
    var attribution by remember { mutableStateOf(VectorTileMap.activeAttribution()) }
    var nextRetryAtMs by remember { mutableLongStateOf(0L) }
    var retryNonce by remember { mutableIntStateOf(0) }
    var roadRoutes by remember { mutableStateOf<Map<RoadRouter.SegmentKey, List<GeoPoint>>>(emptyMap()) }

    val cache = remember { VectorTileCache(maxEntries = 64) }

    fun routePolyline(from: GeoPoint, to: GeoPoint): List<GeoPoint> =
        roadRoutes[RoadRouter.keyFor(from, to)] ?: RoadRouter.cached(from, to) ?: listOf(from, to)

    // Resolve road-following polylines for every connected pair of pins in saved/active trails.
    // Falls back to straight lines while loading, offline, or when pins are off-road.
    LaunchedEffect(allTrails, trailPinIds, pins) {
        val pairs = LinkedHashMap<RoadRouter.SegmentKey, Pair<GeoPoint, GeoPoint>>()
        for (trail in allTrails) {
            val stops = SoundTrailLogic.orderedPins(trail, pins)
            for (i in 0 until stops.size - 1) {
                val a = stops[i].point
                val b = stops[i + 1].point
                pairs[RoadRouter.keyFor(a, b)] = a to b
            }
        }
        if (trailPinIds.size >= 2) {
            val byId = pins.associateBy { it.id }
            val stops = trailPinIds.mapNotNull { byId[it] }
            for (i in 0 until stops.size - 1) {
                val a = stops[i].point
                val b = stops[i + 1].point
                pairs[RoadRouter.keyFor(a, b)] = a to b
            }
        }
        if (pairs.isEmpty()) return@LaunchedEffect

        val missing = pairs.entries.filter { (key, pts) ->
            roadRoutes[key] == null && RoadRouter.cached(pts.first, pts.second) == null
        }
        if (missing.isEmpty()) return@LaunchedEffect

        val gate = Semaphore(3)
        coroutineScope {
            missing.map { (key, pts) ->
                async {
                    gate.withPermit {
                        val poly = RoadRouter.routeBetween(pts.first, pts.second)
                        if (poly.size > 2) key to poly else null
                    }
                }
            }.awaitAll().filterNotNull().takeIf { it.isNotEmpty() }?.let { resolved ->
                roadRoutes = roadRoutes + resolved.toMap()
            }
        }
    }

    val badgeTextPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#101114")
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }

    LaunchedEffect(trailPinIds, viewSize) {
        if (trailPinIds.size < 2 || viewSize.width <= 0f || viewSize.height <= 0f) return@LaunchedEffect
        val byId = pins.associateBy { it.id }
        val points = trailPinIds.mapNotNull { byId[it]?.point }
        if (points.size >= 2) {
            val (c, z) = MapMath.fitTo(points, viewSize.width.toDouble(), viewSize.height.toDouble())
            center = c
            zoom = z
            userMoved = true
        }
    }

    val labelHaloPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            textAlign = Paint.Align.CENTER
            color = Palette.background.toArgb()
        }
    }
    val labelFillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            textAlign = Paint.Align.CENTER
        }
    }

    // Frame every pin (and Home, if set) the first time the view has a size, and re-frame when
    // the set of pins changes — until the user pans or zooms themselves.
    LaunchedEffect(viewSize.width, viewSize.height, pins, userLocation, homePlace) {
        if (viewSize.width <= 0f || viewSize.height <= 0f || userMoved) return@LaunchedEffect
        val points = pins.map { it.point } + listOfNotNull(userLocation, homePlace?.point)
        val (fittedCenter, fittedZoom) = MapMath.fitTo(
            points, viewSize.width.toDouble(), viewSize.height.toDouble()
        )
        center = fittedCenter
        zoom = fittedZoom
    }

    val homePins = remember(pins, homePlace) {
        if (homePlace != null) pins.filter { homePlace.contains(it.point) } else emptyList()
    }
    val nonHomePins = remember(pins, homePlace) {
        if (homePlace != null) pins.filterNot { homePlace.contains(it.point) } else pins
    }

    // A pin picked somewhere else (a search hit, a row in the list) is brought into view with
    // its card open, rather than leaving the listener to hunt for it on the map.
    LaunchedEffect(focusPin?.id) {
        val pin = focusPin ?: return@LaunchedEffect
        val isAtHome = homePlace != null && homePlace.contains(pin.point)
        center = if (isAtHome) homePlace!!.point else pin.point
        zoom = MapMath.clampZoom(maxOf(zoom, FOCUS_ZOOM))
        selectedClusterId = null
        if (isAtHome) {
            selectedId = null
            selectedHome = true
        } else {
            selectedHome = false
            selectedId = pin.id
        }
        userMoved = true
    }

    // Pins dropped inside Home are represented by the single green Home house marker so we never
    // draw a duplicate overlapping pin icon on top of Home.
    val clusters = remember(nonHomePins, center, zoom, viewSize, clusterRadiusPx) {
        PlaceStacker.cluster(
            pins = nonHomePins,
            center = center,
            zoom = zoom,
            widthPx = viewSize.width.toDouble(),
            heightPx = viewSize.height.toDouble(),
            clusterRadiusPx = clusterRadiusPx
        )
    }

    // Keep live references for pointerInput(viewSize) so taps never read stale clusters, pins,
    // Home coordinates, or trails captured on the initial composition before pan/zoom/updates.
    val currentClusters by rememberUpdatedState(clusters)
    val currentHomePlace by rememberUpdatedState(homePlace)
    val currentPins by rememberUpdatedState(pins)
    val currentAllTrails by rememberUpdatedState(allTrails)
    val currentOnDropPin by rememberUpdatedState(onDropPin)

    // A deleted (or externally removed) pin or cluster must not stay selected.
    LaunchedEffect(pins, clusters) {
        if (selectedId != null && pins.none { it.id == selectedId }) selectedId = null
        if (selectedClusterId != null && clusters.none { it.id == selectedClusterId }) {
            selectedClusterId = null
        }
    }

    // Fetch missing vector tiles for the settled viewport concurrently (up to 4 in flight).
    LaunchedEffect(viewSize.width, viewSize.height, center, zoom, retryNonce) {
        if (viewSize.width <= 0f || viewSize.height <= 0f) return@LaunchedEffect
        val grid = computeVisibleGrid(
            center, zoom, viewSize.width.toDouble(), viewSize.height.toDouble()
        ) ?: return@LaunchedEffect

        val missing = LinkedHashSet<TileCoord>()
        var hasAnyCoverage = false
        for (ty in grid.ys) {
            for (tx in grid.xs) {
                val coord = TileCoord.normalized(grid.z, tx, ty) ?: continue
                if (cache.get(coord) == null) {
                    missing.add(coord)
                }
                if (cache.findBest(coord) != null) {
                    hasAnyCoverage = true
                }
            }
        }
        if (missing.isEmpty()) {
            loadState = MapLoadState.IDLE
            return@LaunchedEffect
        }

        delay(FETCH_DEBOUNCE_MS)
        val waitMs = nextRetryAtMs - System.currentTimeMillis()
        if (waitMs > 0L) {
            delay(waitMs.coerceAtMost(FAILURE_BACKOFF_MS))
        }
        if (!hasAnyCoverage) {
            loadState = MapLoadState.LOADING
        }

        var succeeded = 0
        var failed = 0
        val gate = Semaphore(MAX_CONCURRENT_TILES)
        coroutineScope {
            missing.take(MAX_TILES_PER_VIEWPORT).map { coord ->
                async {
                    gate.withPermit {
                        val result = VectorTileMap.fetchTile(coord)
                        if (result is VectorTileFetchResult.Success) {
                            cache.put(result.tile)
                            attribution = VectorTileMap.activeAttribution()
                            mapVersion++
                            true
                        } else {
                            false
                        }
                    }
                }
            }.awaitAll().forEach { ok ->
                if (ok) succeeded++ else failed++
            }
        }

        if (succeeded > 0) {
            nextRetryAtMs = 0L
            loadState = MapLoadState.IDLE
        } else if (failed > 0) {
            nextRetryAtMs = System.currentTimeMillis() + FAILURE_BACKOFF_MS
            loadState = if (hasAnyCoverage) MapLoadState.IDLE else MapLoadState.OFFLINE
        }
    }

    val selected = pins.firstOrNull { it.id == selectedId }
    val selectedCluster = clusters.firstOrNull { it.id == selectedClusterId && it.isStack }

    val mapShape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .clip(mapShape)
            .background(Palette.background)
            .border(1.dp, Palette.border.copy(alpha = .42f), mapShape)
    ) {
        Canvas(
            Modifier.fillMaxSize().clipToBounds()
                .onSizeChanged { viewSize = Size(it.width.toFloat(), it.height.toFloat()) }
                .pointerInput(viewSize) {
                    detectTransformGestures { centroid, pan, zoomChange, _ ->
                        if (viewSize.width <= 0f) return@detectTransformGestures
                        val width = viewSize.width.toDouble()
                        val height = viewSize.height.toDouble()
                        val currentZoom = zoom
                        // The geo point under the fingers before the gesture, so zooming
                        // keeps that exact spot under them.
                        val before = MapMath.worldPixel(center.latitude, center.longitude, currentZoom)
                        val anchor = MapMath.pointAt(
                            before.first + (centroid.x - width / 2.0),
                            before.second + (centroid.y - height / 2.0),
                            currentZoom
                        )
                        val newZoom = MapMath.clampZoom(currentZoom + log2(zoomChange.toDouble().coerceAtLeast(0.05)))
                        val anchorNow = MapMath.worldPixel(anchor.latitude, anchor.longitude, newZoom)
                        var newWorldX = anchorNow.first - centroid.x + width / 2.0
                        val newWorldY = anchorNow.second - centroid.y + height / 2.0
                        // Content follows the finger, so the center slides the other way.
                        newWorldX -= pan.x.toDouble()
                        val moved = MapMath.pointAt(newWorldX, newWorldY - pan.y.toDouble(), newZoom)
                        center = GeoPoint(MapMath.clampLatitude(moved.latitude), moved.longitude)
                        zoom = newZoom
                        userMoved = true
                    }
                }
                .pointerInput(viewSize) {
                    fun worldAt(offset: Offset): Pair<Double, Double> {
                        val width = viewSize.width.toDouble()
                        val height = viewSize.height.toDouble()
                        val world = MapMath.worldPixel(center.latitude, center.longitude, zoom)
                        return world.first + (offset.x - width / 2.0) to
                            world.second + (offset.y - height / 2.0)
                    }

                    fun zoomAt(offset: Offset, steps: Double) {
                        val width = viewSize.width.toDouble()
                        val height = viewSize.height.toDouble()
                        val before = MapMath.worldPixel(center.latitude, center.longitude, zoom)
                        val anchor = MapMath.pointAt(
                            before.first + (offset.x - width / 2.0),
                            before.second + (offset.y - height / 2.0), zoom
                        )
                        val newZoom = MapMath.clampZoom(zoom + steps)
                        val anchorNow = MapMath.worldPixel(anchor.latitude, anchor.longitude, newZoom)
                        val moved = MapMath.pointAt(
                            anchorNow.first - offset.x + width / 2.0,
                            anchorNow.second - offset.y + height / 2.0, newZoom
                        )
                        center = GeoPoint(MapMath.clampLatitude(moved.latitude), moved.longitude)
                        zoom = newZoom
                        userMoved = true
                    }

                    detectTapGestures(
                        onTap = { offset ->
                            if (viewSize.width <= 0f) return@detectTapGestures
                            val width = viewSize.width
                            val height = viewSize.height
                            val hitRadius = 34.dp.toPx()
                            val headOffset = 12.dp.toPx() * 1.8f
                            val hitHome = currentHomePlace?.let { home ->
                                val (hx, hy) = MapMath.screenOffset(
                                    home.point, center, zoom, width.toDouble(), height.toDouble()
                                )
                                val homeCenterY = hy - 14.dp.toPx()
                                abs(hx - offset.x) <= hitRadius && abs(homeCenterY - offset.y) <= hitRadius
                            } == true
                            if (hitHome) {
                                selectedHome = true
                                selectedId = null
                                selectedClusterId = null
                                selectedLeg = null
                                return@detectTapGestures
                            }
                            selectedHome = false
                            val hitCluster = currentClusters.firstOrNull { cluster ->
                                val (mx, my) = MapMath.screenOffset(
                                    cluster.centerPoint, center, zoom, width.toDouble(), height.toDouble()
                                )
                                val headY = my - headOffset
                                abs(mx - offset.x) <= hitRadius && abs(headY - offset.y) <= hitRadius
                            }
                            if (hitCluster != null) {
                                selectedLeg = null
                                if (hitCluster.isStack) {
                                    selectedId = null
                                    selectedClusterId = hitCluster.id
                                } else {
                                    selectedClusterId = null
                                    selectedId = hitCluster.primaryPin.id
                                }
                            } else {
                                // Check if the user tapped a between-pins trail leg midpoint pill.
                                val livePins = currentPins
                                val byId = livePins.associateBy { it.id }
                                var matchedLeg: Pair<SoundTrail, TrailLeg>? = null
                                for (trail in currentAllTrails) {
                                    val stops = SoundTrailLogic.orderedPins(trail, livePins)
                                    for (i in 0 until stops.size - 1) {
                                        val leg = SoundTrailLogic.legBetween(trail, stops[i].id, stops[i + 1].id)
                                            ?: continue
                                        val fromPin = byId[leg.fromPinId] ?: continue
                                        val toPin = byId[leg.toPinId] ?: continue
                                        val midGeo = RoadRouter.midpointOf(routePolyline(fromPin.point, toPin.point))
                                        val (midX, midY) = MapMath.screenOffset(
                                            midGeo, center, zoom, width.toDouble(), height.toDouble()
                                        )
                                        if (abs(midX - offset.x) <= hitRadius && abs(midY - offset.y) <= hitRadius) {
                                            matchedLeg = trail to leg
                                            break
                                        }
                                    }
                                    if (matchedLeg != null) break
                                }
                                selectedId = null
                                selectedClusterId = null
                                selectedLeg = matchedLeg
                            }
                        },
                        onDoubleTap = { offset ->
                            if (viewSize.width <= 0f) return@detectTapGestures
                            zoomAt(offset, 1.0)
                        },
                        onLongPress = { offset ->
                            if (viewSize.width <= 0f) return@detectTapGestures
                            val (wx, wy) = worldAt(offset)
                            val geo = MapMath.pointAt(wx, wy, zoom)
                            val point = GeoPoint(MapMath.clampLatitude(geo.latitude), geo.longitude)
                            if (point.isValid()) currentOnDropPin(point)
                        }
                    )
                }
        ) {
            val width = size.width.toDouble()
            val height = size.height.toDouble()
            if (width <= 0.0 || height <= 0.0) return@Canvas
            clipRect(0f, 0f, size.width, size.height) {
                drawRect(Palette.background)

                @Suppress("UNUSED_EXPRESSION") mapVersion // read so freshly decoded tiles trigger redraw
                drawGraticule(center, zoom, width, height)
                val grid = computeVisibleGrid(center, zoom, width, height)
                if (grid != null) {
                    drawVectorTiles(grid, cache, zoom, width, height, labelHaloPaint, labelFillPaint)
                }

                // The user's own fix, when location permission has produced one.
                userLocation?.let { fix ->
                    val (ux, uy) = MapMath.screenOffset(fix, center, zoom, width, height)
                    if (ux in -20.0..width + 20.0 && uy in -20.0..height + 20.0) {
                        drawCircle(
                            Palette.primary.copy(alpha = .35f), radius = 13.dp.toPx(),
                            center = Offset(ux.toFloat(), uy.toFloat())
                        )
                        drawCircle(
                            Palette.primary, radius = 7.dp.toPx(),
                            center = Offset(ux.toFloat(), uy.toFloat())
                        )
                        drawCircle(
                            Palette.background, radius = 2.5.dp.toPx(),
                            center = Offset(ux.toFloat(), uy.toFloat())
                        )
                    }
                }

                // Saved Sound Trails: draw all trails subtly (following roads when available),
                // highlight the active trail, and accent between-pins legs with their own playlist.
                val pinsByIdForTrails = pins.associateBy { it.id }
                val legDash = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                val segPath = Path()
                for (trail in allTrails) {
                    val isActiveTrail = trailPinIds.isNotEmpty() && trail.pinIds == trailPinIds
                    val stops = SoundTrailLogic.orderedPins(trail, pins)
                    if (stops.size < 2) continue
                    for (i in 0 until stops.size - 1) {
                        val poly = routePolyline(stops[i].point, stops[i + 1].point)
                        segPath.reset()
                        poly.forEachIndexed { ptIdx, geo ->
                            val (sx, sy) = MapMath.screenOffset(geo, center, zoom, width, height)
                            if (ptIdx == 0) segPath.moveTo(sx.toFloat(), sy.toFloat())
                            else segPath.lineTo(sx.toFloat(), sy.toFloat())
                        }
                        val leg = SoundTrailLogic.legBetween(trail, stops[i].id, stops[i + 1].id)
                        val isSelectedLeg = selectedLeg?.second == leg && leg != null
                        if (leg != null) {
                            drawPath(
                                path = segPath,
                                color = Palette.lilac.copy(alpha = if (isSelectedLeg || isActiveTrail) 0.34f else 0.18f),
                                style = Stroke(
                                    width = (if (isSelectedLeg || isActiveTrail) 8.dp else 5.dp).toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                            drawPath(
                                path = segPath,
                                color = Palette.lilac.copy(alpha = if (isSelectedLeg || isActiveTrail) 1f else 0.72f),
                                style = Stroke(
                                    width = (if (isSelectedLeg || isActiveTrail) 3.2.dp else 2.2.dp).toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                    pathEffect = legDash
                                )
                            )
                            // Tappable midpoint music badge placed directly along the road polyline.
                            val midGeo = RoadRouter.midpointOf(poly)
                            val (mx, my) = MapMath.screenOffset(midGeo, center, zoom, width, height)
                            val mid = Offset(mx.toFloat(), my.toFloat())
                            if (mid.x in -30f..(width.toFloat() + 30f) && mid.y in -30f..(height.toFloat() + 30f)) {
                                val r = (if (isSelectedLeg) 11.dp else 8.5.dp).toPx()
                                drawCircle(Palette.background, radius = r + 1.5.dp.toPx(), center = mid)
                                drawCircle(Palette.lilac, radius = r, center = mid)
                                drawCircle(Palette.background, radius = r * 0.34f, center = mid)
                            }
                        } else if (!isActiveTrail) {
                            drawPath(
                                path = segPath,
                                color = Palette.primary.copy(alpha = 0.35f),
                                style = Stroke(
                                    width = 2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                    }
                }

                // Active Sound Trail connecting route polyline + stop numbers.
                if (trailPinIds.size >= 2) {
                    val stops = trailPinIds.mapNotNull { pinsByIdForTrails[it] }
                    if (stops.size >= 2) {
                        val routePath = Path()
                        val screenStops = stops.map { stop ->
                            val (sx, sy) = MapMath.screenOffset(stop.point, center, zoom, width, height)
                            Offset(sx.toFloat(), sy.toFloat())
                        }
                        var started = false
                        for (i in 0 until stops.size - 1) {
                            val poly = routePolyline(stops[i].point, stops[i + 1].point)
                            poly.forEachIndexed { ptIdx, geo ->
                                if (ptIdx == 0 && started) return@forEachIndexed
                                val (sx, sy) = MapMath.screenOffset(geo, center, zoom, width, height)
                                if (!started) {
                                    routePath.moveTo(sx.toFloat(), sy.toFloat())
                                    started = true
                                } else {
                                    routePath.lineTo(sx.toFloat(), sy.toFloat())
                                }
                            }
                        }
                        drawPath(
                            path = routePath,
                            color = Palette.primary.copy(alpha = 0.28f),
                            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                        drawPath(
                            path = routePath,
                            color = Palette.primary,
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                        badgeTextPaint.textSize = 10.dp.toPx()
                        val badgeRadius = 9.dp.toPx()
                        screenStops.forEachIndexed { idx, pt ->
                            if (pt.x in -40f..(width.toFloat() + 40f) && pt.y in -40f..(height.toFloat() + 40f)) {
                                val bx = pt.x + 12.dp.toPx()
                                val by = pt.y - 26.dp.toPx()
                                drawCircle(Palette.primary, radius = badgeRadius, center = Offset(bx, by))
                                drawContext.canvas.nativeCanvas.drawText(
                                    (idx + 1).toString(),
                                    bx,
                                    by + badgeRadius * 0.38f,
                                    badgeTextPaint
                                )
                            }
                        }
                    }
                }

                // Place clusters / pins: selected one last so it never hides under a neighbour.
                val orderedClusters = clusters.sortedBy { cluster ->
                    cluster.id == selectedClusterId || cluster.containsPin(selectedId)
                }
                badgeTextPaint.textSize = 10.5.dp.toPx()
                orderedClusters.forEach { cluster ->
                    val (mx, my) = MapMath.screenOffset(
                        cluster.centerPoint, center, zoom, width, height
                    )
                    if (mx < -60.0 || mx > width + 60.0 || my < -60.0 || my > height + 60.0) {
                        return@forEach
                    }
                    val isSelected = cluster.id == selectedClusterId || cluster.containsPin(selectedId)
                    drawPinMarker(
                        x = mx.toFloat(),
                        y = my.toFloat(),
                        color = if (cluster.isStack) Palette.primary else pinColor(cluster.primaryPin.provider),
                        selected = isSelected,
                        stackCount = cluster.pins.size,
                        countPaint = badgeTextPaint,
                        icon = cluster.primaryPin.icon
                    )
                }

                // Distinct green house marker for the listener's saved Home location.
                homePlace?.let { home ->
                    val (hx, hy) = MapMath.screenOffset(home.point, center, zoom, width, height)
                    if (hx in -60.0..(width + 60.0) && hy in -60.0..(height + 60.0)) {
                        drawHomeMarker(
                            x = hx.toFloat(),
                            y = hy.toFloat(),
                            color = Palette.primary,
                            selected = selectedHome
                        )
                    }
                }
            }
        }

        // Zoom controls — pinch works, but taps must too.
        Column(
            Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            MapControl("+", "Zoom in") {
                if (viewSize.width > 0f) {
                    zoom = MapMath.clampZoom(zoom + 1.0); userMoved = true
                }
            }
            Spacer(Modifier.height(6.dp))
            MapControl("−", "Zoom out") {
                if (viewSize.width > 0f) {
                    zoom = MapMath.clampZoom(zoom - 1.0); userMoved = true
                }
            }
        }

        // The two things a map is for, one tap away: where am I, and put a pin here. Long-press
        // still drops a pin exactly where the finger is; this drops one where you are looking.
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 4.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MapControl("Me", "Centre the map on my location") {
                val fix = userLocation ?: return@MapControl
                center = fix
                zoom = MapMath.clampZoom(maxOf(zoom, FOCUS_ZOOM))
                userMoved = true
            }
            MapControl("Pin", "Drop a soundspot at the centre of the map") {
                if (viewSize.width > 0f) onDropPin(center)
            }
        }

        if (selectedLeg != null && appState != null) {
            val (trail, leg) = selectedLeg!!
            val fromPin = pins.firstOrNull { it.id == leg.fromPinId }
            val toPin = pins.firstOrNull { it.id == leg.toPinId }
            val legPlaylist = appState.playlists.firstOrNull { it.id == leg.playlistId }
            Column(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 4.dp, vertical = 10.dp)
                    .fillMaxWidth()
            ) {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(38.dp).background(Palette.lilac.copy(alpha = 0.16f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.QueueMusic, null, tint = Palette.lilac, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                legPlaylist?.name ?: "Trail leg playlist",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${trail.name} · ${fromPin?.place ?: "Pin"} → ${toPin?.place ?: "Pin"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = Palette.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { selectedLeg = null }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, "Close trail leg", tint = Palette.muted, modifier = Modifier.size(18.dp))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (legPlaylist != null && onPlayPlaylist != null) {
                            PrimaryButton(
                                "Play leg (${legPlaylist.items.size})",
                                { onPlayPlaylist(legPlaylist.id) },
                                Modifier.weight(1f)
                            )
                        }
                        if (onPlayTrail != null) {
                            TextButton(onClick = { onPlayTrail(trail.id) }) {
                                Text("Trail", color = Palette.primary)
                            }
                        }
                        if (onPlayTrailReversed != null) {
                            TextButton(onClick = { onPlayTrailReversed(trail.id) }) {
                                Text("Reverse", color = Palette.lilac)
                            }
                        }
                    }
                }
            }
        } else if (selectedHome && homePlace != null && appState != null) {
            val currentPin = SoundTrailLogic.nearestPinAtLocation(userLocation, pins)
                ?.takeIf { !homePlace.contains(it.point) }
            val homeTargetPin = homePins.firstOrNull()
            val driveLegToHome = if (currentPin != null && homeTargetPin != null) {
                homePins.firstNotNullOfOrNull { hp ->
                    SoundTrailLogic.findLegBetweenPins(
                        fromPinId = currentPin.id,
                        toPinId = hp.id,
                        trails = allTrails,
                        pins = pins,
                        playlists = appState.playlists
                    )
                }
            } else {
                null
            }
            Column(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 4.dp, vertical = 10.dp)
                    .fillMaxWidth().heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (currentPin != null && homeTargetPin != null) {
                    PinDriveMapCard(
                        state = appState,
                        fromPin = currentPin,
                        toPin = driveLegToHome?.toPin ?: homeTargetPin,
                        driveLeg = driveLegToHome,
                        onPlayLeg = { leg ->
                            if (onPlayTrailLeg != null) {
                                onPlayTrailLeg(leg.trail.id, leg.playlist.id)
                            } else {
                                onPlayPlaylist?.invoke(leg.playlist.id)
                            }
                        },
                        onSetPlaylist = onSetBetweenPinsPlaylist?.let { cb ->
                            { plId -> cb(currentPin.id, (driveLegToHome?.toPin ?: homeTargetPin).id, plId) }
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                }
                HomeScheduleMapCard(
                    state = appState,
                    home = homePlace,
                    onSaveRule = { rule -> onSaveHomeRule?.invoke(rule) },
                    onDeleteRule = { id -> onDeleteHomeRule?.invoke(id) },
                    onPlayPlaylist = { id -> onPlayPlaylist?.invoke(id) },
                    onDropPinHere = {
                        selectedHome = false
                        onDropPinAtNamedPlace(homePlace.point, homePlace.label)
                    },
                    onNotice = { msg -> onNotice?.invoke(msg) },
                    onClose = { selectedHome = false }
                )
                homePins.forEach { homePin ->
                    Spacer(Modifier.height(8.dp))
                    PinCard(
                        homePin,
                        userLocation?.distanceTo(homePin.point),
                        onPlay = { onPlay(homePin) },
                        onMap = { onMap(homePin.point) },
                        onDelete = { onDelete(homePin) },
                        onToggleAutoPlay = onToggleAutoPlay?.let { cb -> { cb(homePin) } },
                        onEdit = onEditPin?.let { cb -> { cb(homePin) } },
                        onShare = onSharePin?.let { cb -> { cb(homePin) } }
                    )
                }
            }
        } else if (selectedCluster != null) {
            Column(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 4.dp, vertical = 10.dp)
                    .fillMaxWidth().heightIn(max = 350.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                PlaceStackCard(
                    cluster = selectedCluster,
                    distanceMeters = userLocation?.distanceTo(selectedCluster.centerPoint),
                    onPlayAll = onPlayStack,
                    onPlayPin = onPlay,
                    onInspectPin = { pin ->
                        selectedClusterId = null
                        selectedId = pin.id
                    },
                    onEditPin = onEditPin,
                    onSharePin = onSharePin,
                    onAddPinHere = onDropPinAtNamedPlace,
                    onClose = { selectedClusterId = null }
                )
            }
        } else if (selected != null) {
            val parentStack = clusters.firstOrNull { it.isStack && it.containsPin(selected.id) }
            val currentPin = SoundTrailLogic.nearestPinAtLocation(userLocation, pins)
                ?.takeIf { it.id != selected.id }
            val activeDriveLeg = if (currentPin != null && appState != null) {
                SoundTrailLogic.findLegBetweenPins(
                    fromPinId = currentPin.id,
                    toPinId = selected.id,
                    trails = allTrails,
                    pins = pins,
                    playlists = appState.playlists
                )
            } else {
                null
            }
            val incomingLegs = if (currentPin == null && appState != null) {
                SoundTrailLogic.incomingLegsForPin(
                    toPinId = selected.id,
                    trails = allTrails,
                    pins = pins,
                    playlists = appState.playlists
                )
            } else {
                emptyList()
            }
            Column(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 4.dp, vertical = 10.dp)
                    .fillMaxWidth().heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (parentStack != null) {
                    TextButton(onClick = {
                        selectedId = null
                        selectedClusterId = parentStack.id
                    }) {
                        Text(
                            "← Back to ${parentStack.pins.size} songs at ${parentStack.placeTitle}",
                            color = Palette.primary,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                if (currentPin != null && appState != null) {
                    PinDriveMapCard(
                        state = appState,
                        fromPin = currentPin,
                        toPin = selected,
                        driveLeg = activeDriveLeg,
                        onPlayLeg = { leg ->
                            if (onPlayTrailLeg != null) {
                                onPlayTrailLeg(leg.trail.id, leg.playlist.id)
                            } else {
                                onPlayPlaylist?.invoke(leg.playlist.id)
                            }
                        },
                        onSetPlaylist = onSetBetweenPinsPlaylist?.let { cb ->
                            { plId -> cb(currentPin.id, selected.id, plId) }
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                }
                PinCard(
                    selected,
                    userLocation?.distanceTo(selected.point),
                    onPlay = { onPlay(selected) },
                    onMap = { onMap(selected.point) },
                    onDelete = { onDelete(selected) },
                    onToggleAutoPlay = onToggleAutoPlay?.let { cb -> { cb(selected) } },
                    onEdit = onEditPin?.let { cb -> { cb(selected) } },
                    onShare = onSharePin?.let { cb -> { cb(selected) } },
                    onClose = { selectedId = null }
                )
                if (incomingLegs.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    PinIncomingRidesCard(
                        toPin = selected,
                        legs = incomingLegs,
                        onPlayLeg = { leg ->
                            if (onPlayTrailLeg != null) {
                                onPlayTrailLeg(leg.trail.id, leg.playlist.id)
                            } else {
                                onPlayPlaylist?.invoke(leg.playlist.id)
                            }
                        }
                    )
                }
                if (appState != null && onSaveHomeRule != null && onDeleteHomeRule != null) {
                    Spacer(Modifier.height(8.dp))
                    PinScheduleMapCard(
                        state = appState,
                        pin = selected,
                        onSaveRule = onSaveHomeRule,
                        onDeleteRule = onDeleteHomeRule,
                        onPlayPlaylist = { id -> onPlayPlaylist?.invoke(id) },
                        onNotice = { msg -> onNotice?.invoke(msg) }
                    )
                }
            }
        } else {
            val promptShape = RoundedCornerShape(10.dp)
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .clip(promptShape)
                    .background(Palette.surface.copy(alpha = .90f))
                    .border(1.dp, Palette.border, promptShape)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (pins.isEmpty()) {
                    Text(
                        "No soundspots yet — long-press anywhere on the map or tap Pin to drop one.",
                        color = Palette.text, style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                } else {
                    Text(
                        "Tap a pin to play · long-press to drop a new one",
                        color = Palette.text, style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        Column(
            Modifier.align(Alignment.TopStart).padding(start = 4.dp, top = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                attribution,
                color = Palette.muted, fontSize = 8.5.sp, lineHeight = 10.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(Palette.background.copy(alpha = .72f))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
            val statusText = when (loadState) {
                MapLoadState.IDLE -> null
                MapLoadState.LOADING -> "Loading map…"
                MapLoadState.OFFLINE -> "Map offline · Tap to retry"
            }
            if (statusText != null) {
                val retryModifier = if (loadState == MapLoadState.OFFLINE) {
                    Modifier.clickable {
                        nextRetryAtMs = 0L
                        retryNonce++
                    }
                } else {
                    Modifier
                }
                Text(
                    statusText,
                    color = Palette.text, fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Palette.surface.copy(alpha = .92f))
                        .border(1.dp, Palette.border, RoundedCornerShape(6.dp))
                        .then(retryModifier)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun MapControl(label: String, contentDescription: String, onClick: () -> Unit) {
    Box(
        Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
            .background(Palette.surface.copy(alpha = .92f))
            .border(1.dp, Palette.border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Palette.text, style = MaterialTheme.typography.titleMedium)
    }
}

/** How close the map is when it is aimed at one soundspot. */
private const val FOCUS_ZOOM = 15.0

private const val FETCH_DEBOUNCE_MS = 120L
private const val FAILURE_BACKOFF_MS = 5_000L
private const val MAX_CONCURRENT_TILES = 4
private const val MAX_TILES_PER_VIEWPORT = 24

/** Pin colours match the pills used everywhere else in Soundtrail. */
private fun pinColor(provider: MusicProvider): Color = when (provider) {
    MusicProvider.JELLYFIN -> Palette.jellyfin
    MusicProvider.YOUTUBE_MUSIC -> Palette.youTubeMusic
}

/** Draws subtle latitude/longitude reference lines scaled to [zoom]. */
private fun DrawScope.drawGraticule(
    center: GeoPoint,
    zoom: Double,
    width: Double,
    height: Double
) {
    val worldSize = MapMath.worldSize(zoom)
    val centerPx = MapMath.worldPixel(center.latitude, center.longitude, zoom)
    val topY = (centerPx.second - height / 2.0).coerceIn(0.0, worldSize)
    val bottomY = (centerPx.second + height / 2.0).coerceIn(0.0, worldSize)
    val north = MapMath.pointAt(centerPx.first, topY, zoom).latitude
    val south = MapMath.pointAt(centerPx.first, bottomY, zoom).latitude
    val west = ((centerPx.first - width / 2.0) / worldSize * 360.0 - 180.0).coerceIn(-180.0, 180.0)
    val east = ((centerPx.first + width / 2.0) / worldSize * 360.0 - 180.0).coerceIn(-180.0, 180.0)
    if (south >= north || west >= east) return

    val step = when {
        zoom < 4.0 -> 30.0
        zoom < 6.0 -> 15.0
        zoom < 8.0 -> 5.0
        zoom < 10.0 -> 1.0
        zoom < 12.0 -> 0.25
        zoom < 14.0 -> 0.05
        zoom < 16.0 -> 0.01
        else -> 0.0025
    }
    val stroke = 1f
    val firstLon = ceil(west / step).toInt()
    val lastLon = floor(east / step).toInt()
    for (i in firstLon..lastLon) {
        val lon = i * step
        val x = MapMath.screenOffset(GeoPoint(center.latitude, lon), center, zoom, width, height).first.toFloat()
        if (x in 0f..size.width) {
            drawLine(MapPalette.graticule, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
        }
    }
    val firstLat = ceil(south / step).toInt()
    val lastLat = floor(north / step).toInt()
    for (i in firstLat..lastLat) {
        val lat = i * step
        val y = MapMath.screenOffset(GeoPoint(lat, center.longitude), center, zoom, width, height).second.toFloat()
        if (y in 0f..size.height) {
            drawLine(MapPalette.graticule, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke)
        }
    }
}

private data class ScreenLabel(
    val name: String,
    val rank: LabelRank,
    val priority: Int,
    val x: Float,
    val y: Float
)

/** Projects and renders cached vector tiles (with parent-tile fallback) onto the Compose Canvas. */
private fun DrawScope.drawVectorTiles(
    grid: VisibleTileGrid,
    cache: VectorTileCache,
    zoom: Double,
    width: Double,
    height: Double,
    haloPaint: Paint,
    fillPaint: Paint
) {
    val zoomScale = ((zoom - 10.0).coerceIn(0.0, 7.0) / 7.0).toFloat()
    val path = Path()
    val screenLabels = ArrayList<ScreenLabel>(48)
    val seenLabelKeys = HashSet<String>()
    val side = 1 shl grid.z

    for (ty in grid.ys) {
        for (rawTx in grid.xs) {
            val coord = TileCoord.normalized(grid.z, rawTx, ty) ?: continue
            val tile = cache.findBest(coord) ?: continue

            val slotLeft = (rawTx * grid.slotSize - grid.centerWorldX + width / 2.0).toFloat()
            val slotTop = (ty * grid.slotSize - grid.centerWorldY + height / 2.0).toFloat()
            val slotSizeF = grid.slotSize.toFloat()

            val dz = (grid.z - tile.coord.z).coerceAtLeast(0)
            val factor = 1 shl dz
            val wrappedX = ((rawTx % side) + side) % side
            val subX = wrappedX and (factor - 1)
            val subY = ty and (factor - 1)
            val tileOriginX = slotLeft - subX * slotSizeF
            val tileOriginY = slotTop - subY * slotSizeF
            val tileScale = (slotSizeF * factor) / tile.extent.toFloat()

            val clipLeft = maxOf(0f, slotLeft)
            val clipTop = maxOf(0f, slotTop)
            val clipRight = minOf(size.width, slotLeft + slotSizeF + 0.5f)
            val clipBottom = minOf(size.height, slotTop + slotSizeF + 0.5f)
            if (clipRight <= clipLeft || clipBottom <= clipTop) continue

            clipRect(
                left = clipLeft,
                top = clipTop,
                right = clipRight,
                bottom = clipBottom
            ) {
                for (shape in tile.shapes) {
                    if (shape.kind == VectorFeatureKind.BUILDING && zoom < 14.5) continue
                    path.reset()
                    for (ring in shape.rings) {
                        if (ring.size < 4) continue
                        path.moveTo(
                            tileOriginX + ring[0] * tileScale,
                            tileOriginY + ring[1] * tileScale
                        )
                        var i = 2
                        while (i + 1 < ring.size) {
                            path.lineTo(
                                tileOriginX + ring[i] * tileScale,
                                tileOriginY + ring[i + 1] * tileScale
                            )
                            i += 2
                        }
                        if (shape.kind.isArea) path.close()
                    }
                    if (shape.kind.isArea) {
                        drawPath(path, color = areaFillColor(shape.kind), style = Fill)
                        if (shape.kind == VectorFeatureKind.BUILDING) {
                            drawPath(
                                path,
                                color = MapPalette.buildingStroke,
                                style = Stroke(width = 0.75.dp.toPx())
                            )
                        }
                    } else {
                        drawPath(
                            path,
                            color = lineStrokeColor(shape.kind),
                            style = Stroke(
                                width = lineWidthDp(shape.kind, zoomScale).dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                }
            }

            // Collect interior labels once per tile slot for a clean, unclipped label pass on top.
            for (label in tile.labels) {
                if (label.x < 0 || label.x > tile.extent || label.y < 0 || label.y > tile.extent) continue
                val lx = tileOriginX + label.x * tileScale
                val ly = tileOriginY + label.y * tileScale
                if (lx < 24f || lx > size.width - 24f || ly < 24f || ly > size.height - 24f) continue
                val key = "${label.rank.ordinal}:${label.name}"
                if (seenLabelKeys.add(key)) {
                    screenLabels.add(ScreenLabel(label.name, label.rank, label.priority, lx, ly))
                }
            }
        }
    }

    if (screenLabels.isNotEmpty()) {
        screenLabels.sortWith(compareBy<ScreenLabel> { it.rank.ordinal }.thenBy { it.priority })
        drawScreenLabels(screenLabels, haloPaint, fillPaint)
    }
}

private fun areaFillColor(kind: VectorFeatureKind): Color = when (kind) {
    VectorFeatureKind.WATER_AREA -> MapPalette.waterArea
    VectorFeatureKind.PARK -> MapPalette.park
    VectorFeatureKind.BUILDING -> MapPalette.buildingFill
    else -> Color.Transparent
}

private fun lineStrokeColor(kind: VectorFeatureKind): Color = when (kind) {
    VectorFeatureKind.WATERWAY -> MapPalette.waterway
    VectorFeatureKind.BOUNDARY -> MapPalette.boundary
    VectorFeatureKind.RAILWAY -> MapPalette.railway
    VectorFeatureKind.ROAD_MINOR -> MapPalette.roadMinor
    VectorFeatureKind.ROAD_RESIDENTIAL -> MapPalette.roadResidential
    VectorFeatureKind.ROAD_TERTIARY -> MapPalette.roadTertiary
    VectorFeatureKind.ROAD_SECONDARY -> MapPalette.roadSecondary
    VectorFeatureKind.ROAD_PRIMARY -> MapPalette.roadPrimary
    VectorFeatureKind.ROAD_MOTORWAY -> MapPalette.roadMotorway
    else -> MapPalette.roadMinor
}

private fun lineWidthDp(kind: VectorFeatureKind, zoomScale: Float): Float = when (kind) {
    VectorFeatureKind.WATERWAY -> 1.4f + zoomScale * 2.2f
    VectorFeatureKind.BOUNDARY -> 1.0f + zoomScale * 0.5f
    VectorFeatureKind.RAILWAY -> 0.9f + zoomScale * 0.8f
    VectorFeatureKind.ROAD_MINOR -> 0.75f + zoomScale * 0.9f
    VectorFeatureKind.ROAD_RESIDENTIAL -> 1.1f + zoomScale * 1.9f
    VectorFeatureKind.ROAD_TERTIARY -> 1.5f + zoomScale * 2.5f
    VectorFeatureKind.ROAD_SECONDARY -> 2.0f + zoomScale * 3.0f
    VectorFeatureKind.ROAD_PRIMARY -> 2.5f + zoomScale * 3.5f
    VectorFeatureKind.ROAD_MOTORWAY -> 3.0f + zoomScale * 3.8f
    else -> 1.0f
}

private data class LabelBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun overlaps(other: LabelBounds): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top
}

/** Draws place and water names with dark halos and screen-space collision avoidance. */
private fun DrawScope.drawScreenLabels(
    labels: List<ScreenLabel>,
    haloPaint: Paint,
    fillPaint: Paint
) {
    val placed = ArrayList<LabelBounds>(28)
    val marginX = 10.dp.toPx()
    val marginY = 6.dp.toPx()
    val canvas = drawContext.canvas.nativeCanvas
    for (label in labels) {
        if (placed.size >= 28) break
        val textSizePx = when (label.rank) {
            LabelRank.COUNTRY -> 13.5.sp.toPx()
            LabelRank.STATE -> 11.5.sp.toPx()
            LabelRank.CITY -> 13.sp.toPx()
            LabelRank.TOWN -> 11.5.sp.toPx()
            LabelRank.SUBURB -> 11.sp.toPx()
            LabelRank.NEIGHBOURHOOD -> 10.5.sp.toPx()
            LabelRank.WATER -> 11.sp.toPx()
        }
        val typeface = when (label.rank) {
            LabelRank.COUNTRY, LabelRank.CITY, LabelRank.TOWN -> Typeface.DEFAULT_BOLD
            LabelRank.WATER -> Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
            LabelRank.STATE, LabelRank.SUBURB, LabelRank.NEIGHBOURHOOD -> Typeface.DEFAULT
        }
        val colorArgb = when (label.rank) {
            LabelRank.COUNTRY -> Palette.text.copy(alpha = 0.92f).toArgb()
            LabelRank.STATE -> Palette.secondary.copy(alpha = 0.92f).toArgb()
            LabelRank.CITY -> Palette.text.toArgb()
            LabelRank.TOWN -> Palette.text.copy(alpha = 0.94f).toArgb()
            LabelRank.SUBURB -> Palette.secondary.toArgb()
            LabelRank.NEIGHBOURHOOD -> Palette.muted.toArgb()
            LabelRank.WATER -> MapPalette.waterLabel.toArgb()
        }
        fillPaint.textSize = textSizePx
        fillPaint.typeface = typeface
        fillPaint.color = colorArgb
        val halfWidth = fillPaint.measureText(label.name) / 2f
        val box = LabelBounds(
            left = label.x - halfWidth - marginX,
            top = label.y - textSizePx - marginY,
            right = label.x + halfWidth + marginX,
            bottom = label.y + marginY
        )
        var collides = false
        for (existing in placed) {
            if (box.overlaps(existing)) {
                collides = true
                break
            }
        }
        if (collides) continue
        placed.add(box)
        haloPaint.textSize = textSizePx
        haloPaint.typeface = typeface
        haloPaint.strokeWidth = 3.5.dp.toPx()
        canvas.drawText(label.name, label.x, label.y, haloPaint)
        canvas.drawText(label.name, label.x, label.y, fillPaint)
    }
}

/**
 * A map marker: round head, pointed tip at (x, y) so the point lands on the exact spot —
 * with a halo behind the selected one.
 */
private fun DrawScope.drawPinMarker(
    x: Float,
    y: Float,
    color: Color,
    selected: Boolean,
    stackCount: Int = 1,
    countPaint: Paint? = null,
    icon: PinIcon = PinIcon.DEFAULT
) {
    val baseRadius = if (stackCount > 1) {
        if (selected) 16.5.dp else 13.5.dp
    } else {
        if (selected) 15.dp else 12.dp
    }
    val radius = baseRadius.toPx()
    val headY = y - radius * 1.8f
    if (selected) {
        drawCircle(color.copy(alpha = .28f), radius = radius * 2.2f, center = Offset(x, headY))
    }
    if (stackCount > 1) {
        // Subtle offset halo ring indicating stacked memories at this place.
        drawCircle(
            Palette.youTubeMusic.copy(alpha = 0.7f),
            radius = radius * 0.92f,
            center = Offset(x + 3.dp.toPx(), headY - 2.5.dp.toPx())
        )
    }
    val stem = Path().apply {
        moveTo(x, y)
        lineTo(x - radius * 0.68f, headY - radius * 0.5f)
        lineTo(x + radius * 0.68f, headY - radius * 0.5f)
        close()
    }
    drawPath(stem, color)
    drawCircle(color, radius = radius, center = Offset(x, headY))
    if (stackCount > 1 && countPaint != null) {
        val label = if (stackCount > 99) "99+" else stackCount.toString()
        drawContext.canvas.nativeCanvas.drawText(
            label,
            x,
            headY + radius * 0.34f,
            countPaint
        )
    } else {
        drawPinIconGlyph(x = x, cy = headY, r = radius * 0.52f, icon = icon, tint = Palette.background)
    }
}

/** Draws a crisp minimal vector glyph inside a single pin head for custom [PinIcon]s. */
private fun DrawScope.drawPinIconGlyph(
    x: Float,
    cy: Float,
    r: Float,
    icon: PinIcon,
    tint: Color
) {
    val stroke = (r * 0.34f).coerceAtLeast(1.8f)
    when (icon) {
        PinIcon.DEFAULT -> drawCircle(tint, radius = r * 0.8f, center = Offset(x, cy))
        PinIcon.CHURCH -> {
            // Simple cross
            drawLine(tint, Offset(x, cy - r), Offset(x, cy + r), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(tint, Offset(x - r * 0.7f, cy - r * 0.25f), Offset(x + r * 0.7f, cy - r * 0.25f), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        PinIcon.GYM -> {
            // Dumbbell bar + two weights
            drawLine(tint, Offset(x - r * 0.85f, cy), Offset(x + r * 0.85f, cy), strokeWidth = stroke * 0.85f, cap = StrokeCap.Round)
            drawLine(tint, Offset(x - r * 0.65f, cy - r * 0.6f), Offset(x - r * 0.65f, cy + r * 0.6f), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(tint, Offset(x + r * 0.65f, cy - r * 0.6f), Offset(x + r * 0.65f, cy + r * 0.6f), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        PinIcon.COFFEE -> {
            // Cup body + handle
            drawRect(tint, topLeft = Offset(x - r * 0.65f, cy - r * 0.45f), size = Size(r * 1.05f, r * 1.05f))
            drawCircle(tint, radius = r * 0.32f, center = Offset(x + r * 0.52f, cy + r * 0.05f), style = Stroke(width = stroke * 0.75f))
        }
        PinIcon.PARK -> {
            // Pine tree triangle + trunk
            val tree = Path().apply {
                moveTo(x, cy - r)
                lineTo(x + r * 0.82f, cy + r * 0.45f)
                lineTo(x - r * 0.82f, cy + r * 0.45f)
                close()
            }
            drawPath(tree, tint)
            drawLine(tint, Offset(x, cy + r * 0.4f), Offset(x, cy + r), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        PinIcon.WORK -> {
            // Briefcase body + handle
            drawRect(tint, topLeft = Offset(x - r * 0.85f, cy - r * 0.35f), size = Size(r * 1.7f, r * 1.15f))
            drawLine(tint, Offset(x - r * 0.38f, cy - r * 0.65f), Offset(x + r * 0.38f, cy - r * 0.65f), strokeWidth = stroke * 0.8f, cap = StrokeCap.Round)
        }
        PinIcon.CAR -> {
            // Compact car body + two wheels
            drawRect(tint, topLeft = Offset(x - r * 0.85f, cy - r * 0.25f), size = Size(r * 1.7f, r * 0.75f))
            drawRect(tint, topLeft = Offset(x - r * 0.5f, cy - r * 0.75f), size = Size(r, r * 0.55f))
            drawCircle(tint, radius = r * 0.28f, center = Offset(x - r * 0.48f, cy + r * 0.62f))
            drawCircle(tint, radius = r * 0.28f, center = Offset(x + r * 0.48f, cy + r * 0.62f))
        }
        PinIcon.HOME -> {
            // Mini house roof + body
            val roof = Path().apply {
                moveTo(x, cy - r)
                lineTo(x + r * 0.9f, cy - r * 0.1f)
                lineTo(x - r * 0.9f, cy - r * 0.1f)
                close()
            }
            drawPath(roof, tint)
            drawRect(tint, topLeft = Offset(x - r * 0.6f, cy - r * 0.12f), size = Size(r * 1.2f, r * 0.95f))
        }
        PinIcon.BEACH -> {
            // Sun + horizon wave
            drawCircle(tint, radius = r * 0.45f, center = Offset(x, cy - r * 0.35f))
            drawLine(tint, Offset(x - r * 0.85f, cy + r * 0.45f), Offset(x + r * 0.85f, cy + r * 0.45f), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        PinIcon.MUSIC -> {
            // Quarter note head + stem + flag
            drawCircle(tint, radius = r * 0.38f, center = Offset(x - r * 0.25f, cy + r * 0.48f))
            drawLine(tint, Offset(x + r * 0.08f, cy + r * 0.45f), Offset(x + r * 0.08f, cy - r * 0.85f), strokeWidth = stroke * 0.85f, cap = StrokeCap.Round)
            drawLine(tint, Offset(x + r * 0.08f, cy - r * 0.85f), Offset(x + r * 0.68f, cy - r * 0.45f), strokeWidth = stroke * 0.85f, cap = StrokeCap.Round)
        }
    }
}

/**
 * Distinct Home marker in the same Soundtrail green ([Palette.primary]), shaped as a house
 * with a pitched roof and doorway cutout so Home stands out immediately on the map.
 */
private fun DrawScope.drawHomeMarker(
    x: Float,
    y: Float,
    color: Color,
    selected: Boolean
) {
    val scale = if (selected) 1.22f else 1.0f
    val halfW = 11.dp.toPx() * scale
    val wallH = 10.dp.toPx() * scale
    val roofH = 9.dp.toPx() * scale
    val overhang = 3.dp.toPx() * scale
    val baseY = y - 2.dp.toPx()
    val wallTopY = baseY - wallH
    val roofPeakY = wallTopY - roofH

    if (selected) {
        drawCircle(
            color.copy(alpha = 0.28f),
            radius = 26.dp.toPx(),
            center = Offset(x, wallTopY)
        )
    } else {
        drawCircle(
            color.copy(alpha = 0.16f),
            radius = 19.dp.toPx(),
            center = Offset(x, wallTopY)
        )
    }

    // House walls + pitched roof with a dark halo for crisp contrast over map roads.
    val housePath = Path().apply {
        moveTo(x, roofPeakY)
        lineTo(x + halfW + overhang, wallTopY)
        lineTo(x + halfW, wallTopY)
        lineTo(x + halfW, baseY)
        lineTo(x - halfW, baseY)
        lineTo(x - halfW, wallTopY)
        lineTo(x - halfW - overhang, wallTopY)
        close()
    }
    drawPath(
        path = housePath,
        color = Palette.background,
        style = Stroke(width = 3.dp.toPx(), join = StrokeJoin.Round)
    )
    drawPath(path = housePath, color = color, style = Fill)

    // Door cutout in the center of the house body.
    val doorW = 5.dp.toPx() * scale
    val doorH = 6.5.dp.toPx() * scale
    drawRect(
        color = Palette.background,
        topLeft = Offset(x - doorW / 2f, baseY - doorH),
        size = Size(doorW, doorH)
    )
}

/**
 * Interactive card opened by tapping the green Home house marker on the map.
 * Lets the listener manage multiple Home playlists scheduled by day of week and time of day.
 */
@Composable
private fun HomeScheduleMapCard(
    state: AppState,
    home: HomePlace,
    onSaveRule: (AutomationRule) -> Unit,
    onDeleteRule: (String) -> Unit,
    onPlayPlaylist: (String) -> Unit,
    onDropPinHere: () -> Unit,
    onNotice: (String) -> Unit,
    onClose: () -> Unit
) {
    var adding by remember { mutableStateOf(false) }
    var editingRuleId by remember { mutableStateOf<String?>(null) }
    val homeRules = state.automations.filter { it.requiresHome(state.timeRulesOnlyAtHome) }
    val editingRule = editingRuleId?.let { id -> homeRules.firstOrNull { it.id == id } }

    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .background(Palette.primary.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Home, null, tint = Palette.primary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(home.label, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${homeRules.size} scheduled ${if (homeRules.size == 1) "playlist" else "playlists"} · ${home.radiusMeters.toInt()} m",
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.secondary
                )
            }
            TextButton(onClick = {
                editingRuleId = null
                adding = !adding
            }) {
                Icon(Icons.Rounded.Add, null, tint = Palette.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(2.dp))
                Text(if (adding) "Close" else "Add", color = Palette.primary)
            }
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Close, "Close Home card", tint = Palette.muted, modifier = Modifier.size(18.dp))
            }
        }

        if (homeRules.isEmpty() && !adding) {
            Spacer(Modifier.height(8.dp))
            Text(
                "No scheduled playlists for ${home.label} yet. Tap + Add to set playlists by day of week and time of day.",
                style = MaterialTheme.typography.bodySmall,
                color = Palette.secondary
            )
        } else if (homeRules.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            homeRules.forEach { rule ->
                val playlistName = state.playlists.firstOrNull { it.id == rule.playlistId }?.name
                    ?: "Missing playlist"
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { onPlayPlaylist(rule.playlistId) },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            "Play $playlistName",
                            tint = Palette.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        AutomationRow(
                            rule = rule,
                            playlistName = playlistName,
                            homePlace = home,
                            timeRulesOnlyAtHome = state.timeRulesOnlyAtHome,
                            onToggle = { onSaveRule(rule.copy(enabled = !rule.enabled)) },
                            onDelete = {
                                if (editingRuleId == rule.id) editingRuleId = null
                                onDeleteRule(rule.id)
                            },
                            onEdit = {
                                adding = false
                                editingRuleId = if (editingRuleId == rule.id) null else rule.id
                            }
                        )
                    }
                }
            }
        }

        if (adding || editingRule != null) {
            Spacer(Modifier.height(10.dp))
            RuleForm(
                state = state,
                onNotice = onNotice,
                initialRule = editingRule,
                lockToHome = true,
                onCancel = {
                    adding = false
                    editingRuleId = null
                },
                onSave = { rule ->
                    onSaveRule(rule)
                    adding = false
                    editingRuleId = null
                }
            )
        }

        if (!adding && editingRule == null) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onDropPinHere) {
                Text("Drop a song pin at ${home.label}", color = Palette.lilac)
            }
        }
    }
}

/**
 * Collapsible per-pin schedule card shown under any selected pin on the map so listeners can
 * assign multiple playlists to any soundspot by day of week and time of day (just like Home).
 */
@Composable
private fun PinScheduleMapCard(
    state: AppState,
    pin: MusicPin,
    onSaveRule: (AutomationRule) -> Unit,
    onDeleteRule: (String) -> Unit,
    onPlayPlaylist: (String) -> Unit,
    onNotice: (String) -> Unit
) {
    val pinRules = state.automations.filter { it.matchesPin(pin.id, pin.point) }
    var expanded by remember(pin.id) { mutableStateOf(pinRules.isNotEmpty()) }
    var adding by remember(pin.id) { mutableStateOf(false) }
    var editingRuleId by remember(pin.id) { mutableStateOf<String?>(null) }
    val editingRule = editingRuleId?.let { id -> pinRules.firstOrNull { it.id == id } }

    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Schedule, null, tint = Palette.lilac, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Schedules for ${pin.place}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (pinRules.isEmpty()) "Optional · schedule playlists here by day & time"
                    else "${pinRules.size} scheduled ${if (pinRules.size == 1) "playlist" else "playlists"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.secondary
                )
            }
            TextButton(onClick = {
                expanded = true
                editingRuleId = null
                adding = !adding
            }) {
                Icon(Icons.Rounded.Add, null, tint = Palette.primary, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(2.dp))
                Text(if (adding) "Close" else "Add", color = Palette.primary)
            }
        }

        if (expanded) {
            if (pinRules.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                pinRules.forEach { rule ->
                    val playlistName = state.playlists.firstOrNull { it.id == rule.playlistId }?.name
                        ?: "Missing playlist"
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { onPlayPlaylist(rule.playlistId) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, "Play $playlistName", tint = Palette.primary, modifier = Modifier.size(18.dp))
                        }
                        Box(Modifier.weight(1f)) {
                            AutomationRow(
                                rule = rule,
                                playlistName = playlistName,
                                homePlace = state.homePlace,
                                timeRulesOnlyAtHome = state.timeRulesOnlyAtHome,
                                onToggle = { onSaveRule(rule.copy(enabled = !rule.enabled)) },
                                onDelete = {
                                    if (editingRuleId == rule.id) editingRuleId = null
                                    onDeleteRule(rule.id)
                                },
                                onEdit = {
                                    adding = false
                                    editingRuleId = if (editingRuleId == rule.id) null else rule.id
                                }
                            )
                        }
                    }
                }
            }
            if (adding || editingRule != null) {
                Spacer(Modifier.height(8.dp))
                RuleForm(
                    state = state,
                    onNotice = onNotice,
                    initialRule = editingRule,
                    lockToPin = pin,
                    onCancel = {
                        adding = false
                        editingRuleId = null
                    },
                    onSave = { rule ->
                        onSaveRule(rule)
                        adding = false
                        editingRuleId = null
                    }
                )
            }
        }
    }
}

/**
 * Shown on the map when the listener is currently at [fromPin] and taps a different [toPin]:
 * lets them start the between-pins driving playlist in one tap, or assign/change one right there.
 */
@Composable
private fun PinDriveMapCard(
    state: AppState,
    fromPin: MusicPin,
    toPin: MusicPin,
    driveLeg: TrailLegTrigger?,
    onPlayLeg: (TrailLegTrigger) -> Unit,
    onSetPlaylist: ((String) -> Unit)?
) {
    var picking by remember(fromPin.id, toPin.id) { mutableStateOf(false) }
    val fromLabel = fromPin.place.ifBlank { fromPin.title }
    val toLabel = toPin.place.ifBlank { toPin.title }

    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(34.dp).background(Palette.lilac.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Route, null, tint = Palette.lilac, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Ride: $fromLabel \u2192 $toLabel",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    driveLeg?.playlist?.name ?: "No driving playlist set for this route yet",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (driveLeg != null) Palette.lilac else Palette.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onSetPlaylist != null) {
                TextButton(onClick = { picking = !picking }) {
                    Text(
                        when {
                            picking -> "Done"
                            driveLeg != null -> "Change"
                            else -> "Set"
                        },
                        color = Palette.primary
                    )
                }
            }
        }

        if (driveLeg != null) {
            Spacer(Modifier.height(8.dp))
            PrimaryButton(
                "Play ride: ${driveLeg.playlist.name} (${driveLeg.playlist.items.size})",
                { onPlayLeg(driveLeg) },
                Modifier.fillMaxWidth()
            )
        }

        if (picking && onSetPlaylist != null) {
            Spacer(Modifier.height(8.dp))
            if (state.playlists.isEmpty()) {
                Text(
                    "Create a playlist in the Lists tab first, then pick it here for the drive.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.muted
                )
            } else {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.playlists.forEach { pl ->
                        val selected = driveLeg?.playlist?.id == pl.id
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) Palette.lilac.copy(alpha = 0.2f) else Palette.elevated)
                                .border(
                                    1.dp,
                                    if (selected) Palette.lilac else Palette.border,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    onSetPlaylist(pl.id)
                                    picking = false
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                pl.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) Palette.lilac else Palette.text
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact list of saved between-pins ride playlists that end at [toPin], shown when the listener
 * taps a destination pin while not currently standing at another pin.
 */
@Composable
private fun PinIncomingRidesCard(
    toPin: MusicPin,
    legs: List<TrailLegTrigger>,
    onPlayLeg: (TrailLegTrigger) -> Unit
) {
    val toLabel = toPin.place.ifBlank { toPin.title }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Route, null, tint = Palette.lilac, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "Ride playlists to $toLabel",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(6.dp))
        legs.forEach { leg ->
            val fromLabel = leg.fromPin.place.ifBlank { leg.fromPin.title }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        leg.playlist.name,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "From $fromLabel \u00b7 ${leg.playlist.items.size} songs",
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(onClick = { onPlayLeg(leg) }) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Palette.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("Play ride", color = Palette.primary)
                }
            }
        }
    }
}
