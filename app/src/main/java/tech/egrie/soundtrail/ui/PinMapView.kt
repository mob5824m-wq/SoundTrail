package tech.egrie.soundtrail.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tech.egrie.soundtrail.data.GeoPoint
import tech.egrie.soundtrail.data.MusicPin
import tech.egrie.soundtrail.integrations.MusicProvider
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2

private enum class MapLoadState { IDLE, LOADING, ZOOM_IN, RATE_LIMITED, OFFLINE }

/** Dark cartographic accents matched to [Palette] so pins stay the brightest layer. */
private object MapPalette {
    val graticule = Color(0xFF17191E)
    val park = Color(0xFF17231A)
    val waterArea = Color(0xFF132436)
    val waterway = Color(0xFF1E3A56)
    val buildingFill = Color(0xFF1C1F26)
    val buildingStroke = Color(0xFF272B35)
    val railway = Color(0xFF393E4A)
    val roadMinor = Color(0xFF23262E)
    val roadResidential = Color(0xFF2D313B)
    val roadTertiary = Color(0xFF393F4C)
    val roadSecondary = Color(0xFF474E5E)
    val roadPrimary = Color(0xFF596275)
    val roadMotorway = Color(0xFF707B92)
}

/**
 * An interactive OpenStreetMap map of the user's pins, drawn entirely on-device from
 * vector geometry fetched via the Overpass API (`https://overpass-api.de/api/interpreter`):
 * parks, water, buildings, roads, railways and place labels are projected directly onto a
 * Compose Canvas, then provider-coloured pin markers, the user's fix, and the selected-pin
 * card are drawn on top.
 *
 * Gestures: drag to pan, pinch or double-tap to zoom (anchored under the finger), tap a
 * marker to select it, tap empty map to deselect, long-press to drop a new pin there.
 * Viewing the map queries Overpass for the visible bounding box only — pin coordinates are
 * never sent — and snapshots stay in memory only.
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
    onMap: (GeoPoint) -> Unit,
    onDelete: (MusicPin) -> Unit,
    onDropPin: (GeoPoint) -> Unit,
    modifier: Modifier = Modifier
) {
    var viewSize by remember { mutableStateOf(Size.Zero) }
    var center by remember { mutableStateOf(GeoPoint(0.0, 0.0)) }
    var zoom by remember { mutableStateOf(MapMath.MIN_ZOOM) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var userMoved by remember { mutableStateOf(false) }
    var mapVersion by remember { mutableStateOf(0) }
    var loadState by remember { mutableStateOf(MapLoadState.IDLE) }
    var nextAllowedAtMs by remember { mutableLongStateOf(0L) }

    val cache = remember { OverpassCache() }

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

    // Frame every pin the first time the view has a size, and re-frame when the set of
    // pins changes — until the user pans or zooms themselves.
    LaunchedEffect(viewSize.width, viewSize.height, pins, userLocation) {
        if (viewSize.width <= 0f || viewSize.height <= 0f || userMoved) return@LaunchedEffect
        val points = pins.map { it.point } + listOfNotNull(userLocation)
        val (fittedCenter, fittedZoom) = MapMath.fitTo(
            points, viewSize.width.toDouble(), viewSize.height.toDouble()
        )
        center = fittedCenter
        zoom = fittedZoom
    }

    // A pin picked somewhere else (a search hit, a row in the list) is brought into view with
    // its card open, rather than leaving the listener to hunt for it on the map.
    LaunchedEffect(focusPin?.id) {
        val pin = focusPin ?: return@LaunchedEffect
        center = pin.point
        zoom = MapMath.clampZoom(maxOf(zoom, FOCUS_ZOOM))
        selectedId = pin.id
        userMoved = true
    }

    // A deleted (or externally removed) pin must not stay selected.
    LaunchedEffect(pins) {
        if (selectedId != null && pins.none { it.id == selectedId }) selectedId = null
    }

    // Debounced Overpass fetch for the settled viewport. Small pans stay inside the padded
    // snapshot already cached in memory and issue no network request at all.
    LaunchedEffect(viewSize.width, viewSize.height, center, zoom) {
        if (viewSize.width <= 0f || viewSize.height <= 0f) return@LaunchedEffect
        val viewport = OverpassMap.viewportBounds(
            center, zoom, viewSize.width.toDouble(), viewSize.height.toDouble()
        ) ?: return@LaunchedEffect
        val detail = OverpassMap.detailFor(zoom, viewport)
        if (detail == null) {
            loadState = MapLoadState.ZOOM_IN
            return@LaunchedEffect
        }
        if (cache.isCovered(viewport, detail)) {
            loadState = MapLoadState.IDLE
            return@LaunchedEffect
        }
        delay(FETCH_DEBOUNCE_MS)
        val waitMs = nextAllowedAtMs - System.currentTimeMillis()
        if (waitMs > 0L) {
            delay(waitMs.coerceAtMost(MAX_BACKOFF_MS))
        }
        loadState = MapLoadState.LOADING
        val queryBounds = viewport.padded(
            factor = 1.35,
            maxLatSpan = detail.maxLatSpan,
            maxLonSpan = detail.maxLonSpan
        )
        nextAllowedAtMs = System.currentTimeMillis() + MIN_REQUEST_INTERVAL_MS
        when (val result = OverpassMap.fetchRegion(queryBounds, detail)) {
            is OverpassFetchResult.Success -> {
                cache.put(result.snapshot)
                mapVersion++
                loadState = MapLoadState.IDLE
            }
            is OverpassFetchResult.RateLimited -> {
                val backoffMs = result.retryAfterSeconds.coerceIn(5, 60) * 1000L
                nextAllowedAtMs = System.currentTimeMillis() + backoffMs
                loadState = MapLoadState.RATE_LIMITED
            }
            is OverpassFetchResult.Failed -> {
                nextAllowedAtMs = System.currentTimeMillis() + FAILURE_BACKOFF_MS
                loadState = MapLoadState.OFFLINE
            }
        }
    }

    val selected = pins.firstOrNull { it.id == selectedId }

    Box(modifier) {
        Canvas(
            Modifier.fillMaxSize().onSizeChanged { viewSize = Size(it.width.toFloat(), it.height.toFloat()) }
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
                            val hit = pins.firstOrNull { pin ->
                                val (mx, my) = MapMath.screenOffset(
                                    pin.point, center, zoom, width.toDouble(), height.toDouble()
                                )
                                // Markers are drawn tip-at-(mx,my); the round head sits above it.
                                val headY = my - headOffset
                                abs(mx - offset.x) <= hitRadius && abs(headY - offset.y) <= hitRadius
                            }
                            selectedId = hit?.id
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
                            if (point.isValid()) onDropPin(point)
                        }
                    )
                }
        ) {
            val width = size.width.toDouble()
            val height = size.height.toDouble()
            if (width <= 0.0 || height <= 0.0) return@Canvas
            drawRect(Palette.background)

            @Suppress("UNUSED_EXPRESSION") mapVersion // read so fresh Overpass snapshots trigger redraw
            val viewport = OverpassMap.viewportBounds(center, zoom, width, height)
            if (viewport != null) {
                drawGraticule(viewport, center, zoom, width, height)
                val ways = cache.collectWays(viewport)
                if (ways.isNotEmpty()) {
                    drawOverpassWays(ways, center, zoom, width, height)
                }
                val places = cache.collectPlaces(viewport)
                if (places.isNotEmpty()) {
                    drawPlaceLabels(
                        places, center, zoom, width, height, labelHaloPaint, labelFillPaint
                    )
                }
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

            // Active Sound Trail connecting route polyline + stop numbers.
            if (trailPinIds.size >= 2) {
                val byId = pins.associateBy { it.id }
                val stops = trailPinIds.mapNotNull { byId[it] }
                if (stops.size >= 2) {
                    val routePath = Path()
                    val screenStops = ArrayList<Offset>(stops.size)
                    stops.forEachIndexed { idx, stop ->
                        val (sx, sy) = MapMath.screenOffset(stop.point, center, zoom, width, height)
                        val pt = Offset(sx.toFloat(), sy.toFloat())
                        screenStops.add(pt)
                        if (idx == 0) routePath.moveTo(pt.x, pt.y) else routePath.lineTo(pt.x, pt.y)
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

            // Pins: selected one last so it never hides under a neighbour.
            val ordered = if (selected == null) pins else pins.filterNot { it.id == selected.id } + selected
            ordered.forEach { pin ->
                val (mx, my) = MapMath.screenOffset(pin.point, center, zoom, width, height)
                if (mx < -60.0 || mx > width + 60.0 || my < -60.0 || my > height + 60.0) return@forEach
                drawPinMarker(
                    x = mx.toFloat(), y = my.toFloat(),
                    color = pinColor(pin.provider),
                    selected = pin.id == selectedId
                )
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

        if (selected != null) {
            Column(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 4.dp, vertical = 10.dp)
                    .fillMaxWidth().heightIn(max = 330.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                PinCard(
                    selected,
                    userLocation?.distanceTo(selected.point),
                    onPlay = { onPlay(selected) },
                    onMap = { onMap(selected.point) },
                    onDelete = { onDelete(selected) }
                )
            }
        } else {
            Column(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (pins.isEmpty()) {
                    Text(
                        "No soundspots to show yet — add one from the list, or long-press anywhere on the map.",
                        color = Palette.secondary, style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                } else {
                    Text(
                        "Tap a pin to play · long-press to drop a new one",
                        color = Palette.secondary, style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        Column(
            Modifier.align(Alignment.TopStart).padding(start = 4.dp, top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                "© OpenStreetMap · Overpass API",
                color = Palette.text.copy(alpha = .65f), fontSize = 10.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Palette.background.copy(alpha = .65f))
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
            val statusText = when (loadState) {
                MapLoadState.IDLE -> null
                MapLoadState.LOADING -> "Loading map…"
                MapLoadState.ZOOM_IN -> "Zoom in for street map"
                MapLoadState.RATE_LIMITED -> "Overpass busy — retrying"
                MapLoadState.OFFLINE -> "Map offline"
            }
            if (statusText != null) {
                Text(
                    statusText,
                    color = Palette.secondary, fontSize = 10.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Palette.surface.copy(alpha = .78f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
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

private const val FETCH_DEBOUNCE_MS = 450L
private const val MIN_REQUEST_INTERVAL_MS = 1_200L
private const val FAILURE_BACKOFF_MS = 8_000L
private const val MAX_BACKOFF_MS = 30_000L

/** Pin colours match the pills used everywhere else in Soundtrail. */
private fun pinColor(provider: MusicProvider): Color = when (provider) {
    MusicProvider.JELLYFIN -> Palette.jellyfin
    MusicProvider.YOUTUBE_MUSIC -> Palette.youTubeMusic
}

/** Draws subtle latitude/longitude reference lines scaled to [zoom]. */
private fun DrawScope.drawGraticule(
    viewport: OverpassBounds,
    center: GeoPoint,
    zoom: Double,
    width: Double,
    height: Double
) {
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
    val firstLon = ceil(viewport.west / step).toInt()
    val lastLon = floor(viewport.east / step).toInt()
    for (i in firstLon..lastLon) {
        val lon = i * step
        val x = MapMath.screenOffset(GeoPoint(center.latitude, lon), center, zoom, width, height).first.toFloat()
        if (x in 0f..size.width) {
            drawLine(MapPalette.graticule, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
        }
    }
    val firstLat = ceil(viewport.south / step).toInt()
    val lastLat = floor(viewport.north / step).toInt()
    for (i in firstLat..lastLat) {
        val lat = i * step
        val y = MapMath.screenOffset(GeoPoint(lat, center.longitude), center, zoom, width, height).second.toFloat()
        if (y in 0f..size.height) {
            drawLine(MapPalette.graticule, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke)
        }
    }
}

/** Projects and renders cached OpenStreetMap ways back-to-front on the Compose Canvas. */
private fun DrawScope.drawOverpassWays(
    ways: List<MapWay>,
    center: GeoPoint,
    zoom: Double,
    width: Double,
    height: Double
) {
    val zoomScale = ((zoom - 11.0).coerceIn(0.0, 6.0) / 6.0).toFloat()
    val wrapJumpLimit = (width * 0.75).toFloat()
    val path = Path()
    for (way in ways) {
        val points = way.points
        if (points.size < 2) continue
        path.reset()
        var prevX = 0f
        var started = false
        for (index in 0 until points.size) {
            val pt = points[index]
            val (sx, sy) = MapMath.screenOffset(pt, center, zoom, width, height)
            val x = sx.toFloat()
            val y = sy.toFloat()
            if (!started || abs(x - prevX) > wrapJumpLimit) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
            prevX = x
        }
        if (way.kind.isArea && way.closed) {
            path.close()
            drawPath(path, color = areaFillColor(way.kind), style = Fill)
            if (way.kind == MapFeatureKind.BUILDING) {
                drawPath(path, color = MapPalette.buildingStroke, style = Stroke(width = 0.75.dp.toPx()))
            }
        } else {
            drawPath(
                path,
                color = lineStrokeColor(way.kind),
                style = Stroke(
                    width = lineWidthDp(way.kind, zoomScale).dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }
    }
}

private fun areaFillColor(kind: MapFeatureKind): Color = when (kind) {
    MapFeatureKind.PARK -> MapPalette.park
    MapFeatureKind.WATER_AREA -> MapPalette.waterArea
    MapFeatureKind.BUILDING -> MapPalette.buildingFill
    else -> Color.Transparent
}

private fun lineStrokeColor(kind: MapFeatureKind): Color = when (kind) {
    MapFeatureKind.WATERWAY -> MapPalette.waterway
    MapFeatureKind.RAILWAY -> MapPalette.railway
    MapFeatureKind.ROAD_MINOR -> MapPalette.roadMinor
    MapFeatureKind.ROAD_RESIDENTIAL -> MapPalette.roadResidential
    MapFeatureKind.ROAD_TERTIARY -> MapPalette.roadTertiary
    MapFeatureKind.ROAD_SECONDARY -> MapPalette.roadSecondary
    MapFeatureKind.ROAD_PRIMARY -> MapPalette.roadPrimary
    MapFeatureKind.ROAD_MOTORWAY -> MapPalette.roadMotorway
    else -> MapPalette.roadMinor
}

private fun lineWidthDp(kind: MapFeatureKind, zoomScale: Float): Float = when (kind) {
    MapFeatureKind.WATERWAY -> 1.6f + zoomScale * 2.4f
    MapFeatureKind.RAILWAY -> 1.0f + zoomScale * 0.8f
    MapFeatureKind.ROAD_MINOR -> 0.8f + zoomScale * 1.0f
    MapFeatureKind.ROAD_RESIDENTIAL -> 1.2f + zoomScale * 2.0f
    MapFeatureKind.ROAD_TERTIARY -> 1.6f + zoomScale * 2.6f
    MapFeatureKind.ROAD_SECONDARY -> 2.1f + zoomScale * 3.1f
    MapFeatureKind.ROAD_PRIMARY -> 2.6f + zoomScale * 3.6f
    MapFeatureKind.ROAD_MOTORWAY -> 3.2f + zoomScale * 4.0f
    else -> 1.0f
}

private data class LabelBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun overlaps(other: LabelBounds): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top
}

/** Draws place names with dark halos and simple screen-space collision avoidance. */
private fun DrawScope.drawPlaceLabels(
    places: List<MapPlace>,
    center: GeoPoint,
    zoom: Double,
    width: Double,
    height: Double,
    haloPaint: Paint,
    fillPaint: Paint
) {
    val placed = ArrayList<LabelBounds>(24)
    val marginX = 10.dp.toPx()
    val marginY = 6.dp.toPx()
    val canvas = drawContext.canvas.nativeCanvas
    for (place in places) {
        if (placed.size >= 24) break
        val (sx, sy) = MapMath.screenOffset(place.point, center, zoom, width, height)
        val x = sx.toFloat()
        val y = sy.toFloat()
        if (x < 24f || x > size.width - 24f || y < 24f || y > size.height - 24f) continue
        val textSizePx = when (place.rank) {
            PlaceRank.CITY -> 13.sp.toPx()
            PlaceRank.TOWN -> 11.5.sp.toPx()
            PlaceRank.SUBURB -> 10.5.sp.toPx()
            PlaceRank.NEIGHBOURHOOD -> 9.5.sp.toPx()
        }
        val typeface = when (place.rank) {
            PlaceRank.CITY, PlaceRank.TOWN -> Typeface.DEFAULT_BOLD
            PlaceRank.SUBURB, PlaceRank.NEIGHBOURHOOD -> Typeface.DEFAULT
        }
        val colorArgb = when (place.rank) {
            PlaceRank.CITY -> Palette.text.toArgb()
            PlaceRank.TOWN -> Palette.text.copy(alpha = 0.88f).toArgb()
            PlaceRank.SUBURB -> Palette.secondary.toArgb()
            PlaceRank.NEIGHBOURHOOD -> Palette.muted.toArgb()
        }
        fillPaint.textSize = textSizePx
        fillPaint.typeface = typeface
        fillPaint.color = colorArgb
        val halfWidth = fillPaint.measureText(place.name) / 2f
        val box = LabelBounds(
            left = x - halfWidth - marginX,
            top = y - textSizePx - marginY,
            right = x + halfWidth + marginX,
            bottom = y + marginY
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
        haloPaint.strokeWidth = 3.dp.toPx()
        canvas.drawText(place.name, x, y, haloPaint)
        canvas.drawText(place.name, x, y, fillPaint)
    }
}

/**
 * A map marker: round head, pointed tip at (x, y) so the point lands on the exact spot —
 * with a halo behind the selected one.
 */
private fun DrawScope.drawPinMarker(
    x: Float, y: Float, color: Color, selected: Boolean
) {
    val radius = (if (selected) 15.dp else 12.dp).toPx()
    val headY = y - radius * 1.8f
    if (selected) {
        drawCircle(color.copy(alpha = .28f), radius = radius * 2.2f, center = Offset(x, headY))
    }
    val stem = Path().apply {
        moveTo(x, y)
        lineTo(x - radius * 0.68f, headY - radius * 0.5f)
        lineTo(x + radius * 0.68f, headY - radius * 0.5f)
        close()
    }
    drawPath(stem, color)
    drawCircle(color, radius = radius, center = Offset(x, headY))
    drawCircle(Palette.background, radius = radius * 0.42f, center = Offset(x, headY))
}
