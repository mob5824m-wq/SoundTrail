package mob5824.soundtrail.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.data.MusicPin
import java.util.Locale
import kotlin.math.hypot

/**
 * A single pin or a group of nearby/co-located pins drawn as one marker on [PinMapView].
 *
 * Grouping co-located pins into a Place Stack prevents overlapping markers at the same café,
 * park, or venue while letting the listener play every memory pinned there together.
 */
internal data class MapPlaceCluster(
    val id: String,
    val pins: List<MusicPin>,
    val centerPoint: GeoPoint,
    val placeTitle: String
) {
    val primaryPin: MusicPin get() = pins.first()
    val isStack: Boolean get() = pins.size > 1

    fun containsPin(pinId: String?): Boolean = pinId != null && pins.any { it.id == pinId }
}

/**
 * Pure screen-space + place-aware pin clustering, kept free of Android types so clustering
 * thresholds and zoom-unstacking guarantees are unit-tested on the JVM.
 */
internal object PlaceStacker {
    const val SAME_PLACE_RADIUS_METERS = 40.0
    const val EXACT_SPOT_RADIUS_METERS = 10.0
    const val HIGH_ZOOM_SPLIT_THRESHOLD = 17.5

    fun cluster(
        pins: List<MusicPin>,
        center: GeoPoint,
        zoom: Double,
        widthPx: Double,
        heightPx: Double,
        clusterRadiusPx: Double
    ): List<MapPlaceCluster> {
        if (pins.isEmpty()) return emptyList()
        if (pins.size == 1 || widthPx <= 0.0 || heightPx <= 0.0) {
            return pins.map { pin ->
                MapPlaceCluster(
                    id = pin.id,
                    pins = listOf(pin),
                    centerPoint = pin.point,
                    placeTitle = cleanPlaceTitle(listOf(pin))
                )
            }
        }

        data class Bucket(
            val members: MutableList<MusicPin>,
            var sumLat: Double,
            var sumLon: Double,
            var screenX: Double,
            var screenY: Double
        ) {
            fun centerGeo(): GeoPoint = GeoPoint(
                sumLat / members.size,
                sumLon / members.size
            )
        }

        val buckets = ArrayList<Bucket>()
        for (pin in pins) {
            val (px, py) = MapMath.screenOffset(pin.point, center, zoom, widthPx, heightPx)
            var matched: Bucket? = null
            for (bucket in buckets) {
                val geoCenter = bucket.centerGeo()
                val meters = geoCenter.distanceTo(pin.point)
                val sameNamedPlace = sharesSpecificPlaceName(bucket.members.first(), pin)
                val shouldMerge = when {
                    meters <= EXACT_SPOT_RADIUS_METERS -> true
                    sameNamedPlace && meters <= SAME_PLACE_RADIUS_METERS -> true
                    zoom < HIGH_ZOOM_SPLIT_THRESHOLD &&
                        hypot(px - bucket.screenX, py - bucket.screenY) <= clusterRadiusPx -> true
                    else -> false
                }
                if (shouldMerge) {
                    matched = bucket
                    break
                }
            }
            if (matched != null) {
                val prevCount = matched.members.size
                matched.members.add(pin)
                matched.sumLat += pin.point.latitude
                matched.sumLon += pin.point.longitude
                matched.screenX = (matched.screenX * prevCount + px) / (prevCount + 1)
                matched.screenY = (matched.screenY * prevCount + py) / (prevCount + 1)
            } else {
                buckets.add(
                    Bucket(
                        members = mutableListOf(pin),
                        sumLat = pin.point.latitude,
                        sumLon = pin.point.longitude,
                        screenX = px,
                        screenY = py
                    )
                )
            }
        }

        return buckets.map { bucket ->
            val orderedMembers = bucket.members.sortedByDescending { it.createdAt }
            val centerGeo = bucket.centerGeo()
            MapPlaceCluster(
                id = if (orderedMembers.size == 1) {
                    orderedMembers.first().id
                } else {
                    "stack:" + orderedMembers.first().id
                },
                pins = orderedMembers,
                centerPoint = centerGeo,
                placeTitle = cleanPlaceTitle(orderedMembers)
            )
        }
    }

    private fun sharesSpecificPlaceName(a: MusicPin, b: MusicPin): Boolean {
        val pa = normalizePlace(a.place)
        val pb = normalizePlace(b.place)
        return pa.isNotEmpty() && pa == pb
    }

    private fun normalizePlace(raw: String): String {
        val clean = raw.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty() || clean == "somewhere special" || clean == "saved place") return ""
        return clean
    }

    private fun cleanPlaceTitle(pins: List<MusicPin>): String {
        val named = pins.firstOrNull { normalizePlace(it.place).isNotEmpty() }?.place?.trim()
        return named ?: pins.first().place.ifBlank { "Saved place" }
    }
}

/**
 * Bottom card displayed on [PinMapView] when the listener taps a clustered Place Stack holding
 * two or more soundspots at the same location.
 */
@Composable
internal fun PlaceStackCard(
    cluster: MapPlaceCluster,
    distanceMeters: Double?,
    onPlayAll: (List<MusicPin>) -> Unit,
    onPlayPin: (MusicPin) -> Unit,
    onInspectPin: (MusicPin) -> Unit,
    onEditPin: ((MusicPin) -> Unit)?,
    onSharePin: ((MusicPin) -> Unit)?,
    onAddPinHere: (GeoPoint, String) -> Unit,
    onClose: () -> Unit
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .background(Palette.primary.copy(alpha = .18f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.LocationOn,
                    contentDescription = null,
                    tint = Palette.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    cluster.placeTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLarge
                )
                val subtitle = buildList {
                    add("${cluster.pins.size} soundspots here")
                    distanceMeters?.let { add(formatDistance(it)) }
                }.joinToString(" · ")
                Text(subtitle, color = Palette.secondary, style = MaterialTheme.typography.labelMedium)
            }
            IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Close place stack", tint = Palette.muted)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(Palette.primary)
                    .clickable { onPlayAll(cluster.pins) }
                    .padding(vertical = 9.dp, horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Palette.background,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "Play all (${cluster.pins.size})",
                        color = Palette.background,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(13.dp))
                    .background(Palette.elevated)
                    .border(1.dp, Palette.border, RoundedCornerShape(13.dp))
                    .clickable { onAddPinHere(cluster.centerPoint, cluster.placeTitle) }
                    .padding(vertical = 9.dp, horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = null,
                        tint = Palette.primary,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Add song", color = Palette.text, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        cluster.pins.forEach { pin ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Palette.elevated)
                    .clickable { onInspectPin(pin) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProviderArtwork(
                    provider = pin.provider,
                    modifier = Modifier.size(38.dp),
                    url = pin.url,
                    shape = RoundedCornerShape(10.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        pin.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall
                    )
                    val detail = listOfNotNull(
                        pin.artist.takeIf { it.isNotBlank() },
                        pin.note.takeIf { it.isNotBlank() }
                    ).joinToString(" · ").ifBlank { pin.provider.label }
                    Text(
                        detail,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Palette.secondary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                IconButton(onClick = { onPlayPin(pin) }, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = "Play ${pin.title}",
                        tint = Palette.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (onEditPin != null) {
                    IconButton(onClick = { onEditPin(pin) }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = "Edit ${pin.title}",
                            tint = Palette.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (onSharePin != null) {
                    IconButton(onClick = { onSharePin(pin) }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Rounded.Share,
                            contentDescription = "Share ${pin.title}",
                            tint = Palette.lilac,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
        TextButton(onClick = { onInspectPin(cluster.primaryPin) }) {
            Text("Inspect individual cards →", color = Palette.primary, style = MaterialTheme.typography.labelMedium)
        }
    }
}
