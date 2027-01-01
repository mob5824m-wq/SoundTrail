package mob5824.soundtrail.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.data.Playlist
import mob5824.soundtrail.app.data.SoundTrail
import mob5824.soundtrail.app.data.SoundTrailLogic
import mob5824.soundtrail.app.data.TrailLeg

/**
 * Horizontal strip of saved Sound Trails shown inside the Pins tab so listeners can preview a
 * route on the map, play its stops in order, toggle Walk Mode, or build a new trail.
 */
@Composable
internal fun TrailsPanel(
    trails: List<SoundTrail>,
    pins: List<MusicPin>,
    playlists: List<Playlist> = emptyList(),
    activeTrailId: String?,
    walkModeTrailId: String?,
    walkModeStopIndex: Int = -1,
    userLocation: GeoPoint? = null,
    watchRunning: Boolean = false,
    onSelectTrail: (String?) -> Unit,
    onPlayTrail: (String) -> Unit,
    onPlayTrailReversed: (String) -> Unit = {},
    onPlayLegPlaylist: (String) -> Unit = {},
    onToggleWalkMode: (String) -> Unit,
    onDeleteTrail: (String) -> Unit,
    onNewTrail: () -> Unit,
    onShareTrail: ((SoundTrail, List<MusicPin>) -> Unit)? = null,
    onImportCard: (() -> Unit)? = null,
    onViewOnMap: ((String) -> Unit)? = null
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Route, null, tint = Palette.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Sound Trails", style = MaterialTheme.typography.titleMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onImportCard != null) {
                    TextButton(onClick = onImportCard) {
                        Icon(Icons.Rounded.FileOpen, null, modifier = Modifier.size(15.dp), tint = Palette.lilac)
                        Spacer(Modifier.width(4.dp))
                        Text("Import", color = Palette.lilac)
                    }
                }
                TextButton(
                    onClick = onNewTrail,
                    enabled = pins.size >= 2
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (pins.size >= 2) "New trail" else "Need 2+ pins")
                }
            }
        }

        if (trails.isEmpty()) {
            Text(
                if (pins.size >= 2) {
                    "Group 2 or more soundspots into a route to draw the walk on your map and play it in order."
                } else {
                    "Save at least two soundspots to connect them into a Sound Trail."
                },
                color = Palette.muted,
                style = MaterialTheme.typography.labelMedium
            )
            return
        }

        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            trails.forEach { trail ->
                val selected = trail.id == activeTrailId
                val walking = trail.id == walkModeTrailId
                val stops = SoundTrailLogic.orderedPins(trail, pins)
                val distLabel = SoundTrailLogic.formatTrailDistance(SoundTrailLogic.totalDistanceMeters(stops))
                val shape = RoundedCornerShape(14.dp)
                Column(
                    Modifier
                        .clip(shape)
                        .background(if (selected) Palette.primary.copy(alpha = 0.14f) else Palette.surface)
                        .border(
                            1.dp,
                            if (selected) Palette.primary.copy(alpha = 0.6f) else Palette.border,
                            shape
                        )
                        .clickable { onSelectTrail(if (selected) null else trail.id) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        trail.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (selected) Palette.primary else Palette.text
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "${stops.size} stops · $distLabel" + if (walking) " · Walk on" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (walking) Palette.primary else Palette.secondary
                    )
                }
            }
        }

        val activeTrail = trails.firstOrNull { it.id == activeTrailId }
        if (activeTrail != null) {
            val stops = SoundTrailLogic.orderedPins(activeTrail, pins)
            val walking = activeTrail.id == walkModeTrailId
            Spacer(Modifier.height(10.dp))
            SurfaceCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(activeTrail.name, style = MaterialTheme.typography.titleMedium)
                        val distLabel = SoundTrailLogic.formatTrailDistance(
                            SoundTrailLogic.totalDistanceMeters(stops)
                        )
                        Text(
                            "${stops.size} stops · $distLabel",
                            color = Palette.secondary,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    if (onViewOnMap != null) {
                        TextButton(onClick = { onViewOnMap(activeTrail.id) }) {
                            Text("Map", color = Palette.primary)
                        }
                    }
                    IconButton(onClick = { onDeleteTrail(activeTrail.id) }) {
                        Icon(Icons.Rounded.Delete, "Delete trail", tint = Palette.muted)
                    }
                    if (onShareTrail != null && stops.isNotEmpty()) {
                        IconButton(onClick = { onShareTrail(activeTrail, stops) }) {
                            Icon(Icons.Rounded.Share, "Share ${activeTrail.name}", tint = Palette.lilac)
                        }
                    }
                }
                if (walking) {
                    val progress = SoundTrailLogic.progress(
                        trail = activeTrail,
                        stops = stops,
                        currentStopIndex = walkModeStopIndex,
                        location = userLocation
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Palette.primary.copy(alpha = 0.14f))
                            .border(1.dp, Palette.primary.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(
                            progress.summaryLine(handsFreeGps = watchRunning),
                            color = Palette.primary,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                if (activeTrail.note.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        activeTrail.note,
                        color = Palette.secondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(Modifier.height(8.dp))
                val playlistsById = playlists.associateBy { it.id }
                stops.forEachIndexed { idx, pin ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(20.dp).background(Palette.primary, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${idx + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Palette.background
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            listOfNotNull(
                                pin.title,
                                pin.place.takeIf { it.isNotBlank() }
                            ).joinToString(" · "),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = Palette.text
                        )
                    }
                    if (idx + 1 < stops.size) {
                        val leg = SoundTrailLogic.legBetween(activeTrail, pin.id, stops[idx + 1].id)
                        val legPlaylist = leg?.let { playlistsById[it.playlistId] }
                        if (legPlaylist != null) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 24.dp, top = 2.dp, bottom = 4.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Palette.lilac.copy(alpha = 0.12f))
                                    .border(1.dp, Palette.lilac.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                    .clickable { onPlayLegPlaylist(legPlaylist.id) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.QueueMusic,
                                    null,
                                    tint = Palette.lilac,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Between stops · ${legPlaylist.name} (${legPlaylist.items.size})",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Palette.lilac,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    Icons.Rounded.PlayArrow,
                                    "Play ${legPlaylist.name}",
                                    tint = Palette.lilac,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PrimaryButton(
                        "Play trail",
                        { onPlayTrail(activeTrail.id) },
                        Modifier.weight(1f),
                        enabled = stops.isNotEmpty()
                    )
                    TextButton(
                        onClick = { onPlayTrailReversed(activeTrail.id) },
                        enabled = stops.size >= 2
                    ) {
                        Text("Reverse", color = Palette.lilac)
                    }
                    TextButton(
                        onClick = { onToggleWalkMode(activeTrail.id) }
                    ) {
                        Icon(
                            Icons.Rounded.DirectionsWalk,
                            null,
                            tint = if (walking) Palette.primary else Palette.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (walking) "Walk on" else "Walk",
                            color = if (walking) Palette.primary else Palette.secondary
                        )
                    }
                }
            }
        }
    }
}

/** Full-screen editor to build a new Sound Trail from existing soundspots. */
@Composable
internal fun TrailCreatorScreen(
    pins: List<MusicPin>,
    playlists: List<Playlist> = emptyList(),
    onBack: () -> Unit,
    onSave: (name: String, note: String, pinIds: List<String>, legs: List<TrailLeg>) -> Boolean
) {
    var name by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var chosenIds by rememberSaveable { mutableStateOf(listOf<String>()) }
    // Encoded as "fromPinId|toPinId|playlistId" so it survives configuration changes cleanly.
    var legEntries by rememberSaveable { mutableStateOf(listOf<String>()) }

    fun selectedLegPlaylist(fromId: String, toId: String): String? {
        val prefix = "$fromId|$toId|"
        return legEntries.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.takeIf { it.isNotBlank() }
    }

    fun setLegPlaylist(fromId: String, toId: String, playlistId: String?) {
        val prefix = "$fromId|$toId|"
        val without = legEntries.filterNot { it.startsWith(prefix) }
        legEntries = if (playlistId.isNullOrBlank()) without else without + "$prefix$playlistId"
    }

    val byId = pins.associateBy { it.id }
    val chosenPins = chosenIds.mapNotNull { byId[it] }
    val distance = SoundTrailLogic.formatTrailDistance(SoundTrailLogic.totalDistanceMeters(chosenPins))

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        IconButton(onClick = onBack) {
            Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = Palette.text)
        }
        Spacer(Modifier.height(8.dp))
        Eyebrow("SOUND TRAIL")
        Spacer(Modifier.height(4.dp))
        Text("New route story", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(4.dp))
        Text(
            "Pick two or more pins in the order you walk or drive them.",
            color = Palette.secondary,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(14.dp))

        SurfaceCard(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(60) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Trail name *") },
                placeholder = { Text("Rainy Evening Walk") }
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(200) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Story note (optional)") },
                placeholder = { Text("Songs along the waterfront after sunset") }
            )
        }

        if (chosenPins.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            SurfaceCard(Modifier.fillMaxWidth()) {
                Text(
                    "Route order · ${chosenPins.size} stops ($distance)",
                    style = MaterialTheme.typography.titleMedium,
                    color = Palette.primary
                )
                Spacer(Modifier.height(8.dp))
                chosenPins.forEachIndexed { idx, pin ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(22.dp).background(Palette.primary, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${idx + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Palette.background
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(pin.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium)
                            if (pin.place.isNotBlank()) {
                                Text(pin.place, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = Palette.muted, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        IconButton(
                            onClick = {
                                if (idx > 0) {
                                    val mutable = chosenIds.toMutableList()
                                    val moved = mutable.removeAt(idx)
                                    mutable.add(idx - 1, moved)
                                    chosenIds = mutable
                                }
                            },
                            enabled = idx > 0
                        ) {
                            Icon(Icons.Rounded.KeyboardArrowUp, "Move up", tint = Palette.secondary)
                        }
                        IconButton(
                            onClick = {
                                if (idx < chosenIds.lastIndex) {
                                    val mutable = chosenIds.toMutableList()
                                    val moved = mutable.removeAt(idx)
                                    mutable.add(idx + 1, moved)
                                    chosenIds = mutable
                                }
                            },
                            enabled = idx < chosenIds.lastIndex
                        ) {
                            Icon(Icons.Rounded.KeyboardArrowDown, "Move down", tint = Palette.secondary)
                        }
                    }
                    if (idx + 1 < chosenPins.size) {
                        val nextPin = chosenPins[idx + 1]
                        val currentPlaylistId = selectedLegPlaylist(pin.id, nextPin.id)
                        val fromLabel = pin.place.takeIf {
                            it.isNotBlank() && !it.equals("Somewhere special", ignoreCase = true)
                        } ?: pin.title
                        val toLabel = nextPin.place.takeIf {
                            it.isNotBlank() && !it.equals("Somewhere special", ignoreCase = true)
                        } ?: nextPin.title
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 26.dp, top = 2.dp, bottom = 8.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Palette.elevated)
                                .border(1.dp, Palette.border, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(
                                "Between $fromLabel \u2192 $toLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = Palette.lilac
                            )
                            if (playlists.isEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "Create a playlist in Lists to play a separate playlist between these pins.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Palette.muted
                                )
                            } else {
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val noneSelected = currentPlaylistId == null
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (noneSelected) Palette.primary.copy(alpha = 0.18f) else Palette.surface)
                                            .border(
                                                1.dp,
                                                if (noneSelected) Palette.primary else Palette.border,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .clickable { setLegPlaylist(pin.id, nextPin.id, null) }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            "None",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (noneSelected) Palette.primary else Palette.secondary
                                        )
                                    }
                                    playlists.forEach { pl ->
                                        val picked = currentPlaylistId == pl.id
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (picked) Palette.lilac.copy(alpha = 0.2f) else Palette.surface)
                                                .border(
                                                    1.dp,
                                                    if (picked) Palette.lilac else Palette.border,
                                                    RoundedCornerShape(8.dp)
                                                )
                                                .clickable { setLegPlaylist(pin.id, nextPin.id, pl.id) }
                                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                        ) {
                                            Text(
                                                pl.name,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (picked) Palette.lilac else Palette.text
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        SurfaceCard(Modifier.fillMaxWidth()) {
            Text("Tap soundspots to include", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            pins.forEach { pin ->
                val included = pin.id in chosenIds
                val shape = RoundedCornerShape(12.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(shape)
                        .background(if (included) Palette.primary.copy(alpha = 0.14f) else Palette.elevated)
                        .border(
                            1.dp,
                            if (included) Palette.primary.copy(alpha = 0.55f) else Palette.border,
                            shape
                        )
                        .clickable {
                            chosenIds = if (included) chosenIds - pin.id else chosenIds + pin.id
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            pin.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (included) Palette.primary else Palette.text
                        )
                        val detail = listOfNotNull(
                            pin.artist.takeIf { it.isNotBlank() },
                            pin.place.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")
                        if (detail.isNotBlank()) {
                            Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = Palette.muted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (included) {
                        Icon(Icons.Rounded.Check, null, tint = Palette.primary, modifier = Modifier.size(18.dp))
                    } else {
                        Icon(Icons.Rounded.Add, null, tint = Palette.muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        PrimaryButton(
            "Save Sound Trail",
            {
                val legs = buildList {
                    for (i in 0 until chosenPins.size - 1) {
                        val fromId = chosenPins[i].id
                        val toId = chosenPins[i + 1].id
                        val plId = selectedLegPlaylist(fromId, toId)
                        if (!plId.isNullOrBlank()) {
                            add(TrailLeg(fromPinId = fromId, toPinId = toId, playlistId = plId))
                        }
                    }
                }
                if (onSave(name.trim(), note.trim(), chosenIds, legs)) onBack()
            },
            Modifier.fillMaxWidth(),
            enabled = name.isNotBlank() && chosenIds.size >= 2
        )
        Spacer(Modifier.height(24.dp))
    }
}
