package mob5824.soundtrail.app.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import mob5824.soundtrail.app.AppState
import mob5824.soundtrail.app.OfflineAudioItem
import mob5824.soundtrail.app.automation.AutomationRule
import mob5824.soundtrail.app.automation.HomePlace
import mob5824.soundtrail.app.automation.MotionKind
import mob5824.soundtrail.app.data.Playlist
import mob5824.soundtrail.app.data.PlaylistItem
import mob5824.soundtrail.app.integrations.MusicLinkParser
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.integrations.YouTubeMusicCollection
import java.time.LocalTime
import java.util.Locale
import java.util.UUID

/** Everything the Lists tab can ask the app to do. */
data class ListsActions(
    val onToggleWatch: (Boolean) -> Unit,
    val onNewPlaylist: (name: String, place: String) -> Unit,
    val onSetPlaylistPlace: (playlistId: String, place: String) -> Unit,
    val onPlayPlaylist: (String) -> Unit,
    val onDeletePlaylist: (String) -> Unit,
    val onAddSong: (playlistId: String, title: String, artist: String, url: String) -> Unit,
    val onRemoveSong: (playlistId: String, itemId: String) -> Unit,
    val onPlaySong: (PlaylistItem) -> Unit,
    val onQueueSong: (PlaylistItem) -> Unit = {},
    val onDownloadJellyfin: (playlistId: String, itemId: String) -> Unit,
    val onRemoveOfflineAudio: (playlistId: String, itemId: String) -> Unit,
    val onRemoveOfflineFile: (fileName: String) -> Unit,
    val onClearAllOfflineAudio: () -> Unit,
    val onImportAudio: (playlistId: String, item: PlaylistItem) -> Unit,
    val onSaveRule: (AutomationRule) -> Unit,
    val onDeleteRule: (String) -> Unit
)

@Composable
internal fun ListsScreen(
    state: AppState,
    actions: ListsActions,
    communityPlaylists: CommunityPlaylistActions,
    onRequestSavePlaylist: (YouTubeMusicCollection, String?) -> Unit,
    onNotice: (String) -> Unit,
    onOpenSettings: () -> Unit = {}
) {
    var openPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var newPlaylistName by rememberSaveable { mutableStateOf("") }
    var newPlaylistPlace by rememberSaveable { mutableStateOf("") }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(Modifier.height(18.dp))
            BrandHeader()

            Spacer(Modifier.height(20.dp))
            Eyebrow("PLAYLISTS")
            Spacer(Modifier.height(5.dp))
            Text("Your music lists", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(4.dp))
            Text("Create playlists, search and use community playlists, link a list to a place, or attach offline audio.",
                color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
        }
        val openList = openPlaylistId?.let { id -> state.playlists.firstOrNull { it.id == id } }
        if (openList != null) {
            item {
                PlaylistDetailCard(
                    playlist = openList, state = state, actions = actions, onNotice = onNotice,
                    onBack = { openPlaylistId = null }
                )
            }
            item {
                CommunityPlaylistsCard(
                    state = state,
                    actions = communityPlaylists,
                    onRequestSave = { collection -> onRequestSavePlaylist(collection, openList.id) },
                    initiallyExpanded = false,
                    targetPlaylistName = openList.name
                )
                Spacer(Modifier.height(12.dp))
            }
        } else {
            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = Palette.primary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(9.dp))
                        Text("Playlists", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    if (state.playlists.isEmpty()) {
                        Text("No playlists yet. Make one, add songs, or link it to a place.",
                            color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                    }
                    state.playlists.forEach { playlist ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .clickable { openPlaylistId = playlist.id }
                                .padding(vertical = 9.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(playlist.name, style = MaterialTheme.typography.titleMedium)
                                val songCount = "${playlist.items.size} ${if (playlist.items.size == 1) "song" else "songs"}"
                                val subtitle = if (playlist.place.isNotBlank()) "${playlist.place} · $songCount" else songCount
                                Text(subtitle,
                                    color = Palette.secondary, style = MaterialTheme.typography.labelMedium)
                            }
                            if (playlist.items.isNotEmpty()) {
                                IconButton(onClick = { actions.onPlayPlaylist(playlist.id) }) {
                                    Icon(Icons.Rounded.PlayArrow, "Play ${playlist.name}",
                                        tint = Palette.primary, modifier = Modifier.size(20.dp))
                                }
                            }
                            IconButton(onClick = { actions.onDeletePlaylist(playlist.id) }) {
                                Icon(Icons.Rounded.Delete, "Delete ${playlist.name}",
                                    tint = Palette.muted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = newPlaylistName, onValueChange = { newPlaylistName = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("New playlist name") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = newPlaylistPlace, onValueChange = { newPlaylistPlace = it.take(80) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Place (optional)") },
                        placeholder = { Text("Gym, Work, Coffee shop…") },
                        leadingIcon = { Icon(Icons.Rounded.LocationOn, null, tint = Palette.primary) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                    )
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton("Create playlist", {
                        actions.onNewPlaylist(newPlaylistName, newPlaylistPlace)
                        newPlaylistName = ""
                        newPlaylistPlace = ""
                    }, Modifier.fillMaxWidth(), enabled = newPlaylistName.isNotBlank())
                }
            }
            item {
                CommunityPlaylistsCard(
                    state = state,
                    actions = communityPlaylists,
                    onRequestSave = { collection -> onRequestSavePlaylist(collection, null) },
                    initiallyExpanded = state.playlists.isEmpty()
                )
            }
        }
        item {
            TextButton(onClick = onOpenSettings) {
                Icon(Icons.Rounded.Settings, null, tint = Palette.lilac, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Automations, location watch & offline storage", color = Palette.lilac)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
internal fun OfflineAudioManagerDialog(
    state: AppState,
    onDismiss: () -> Unit,
    onRemoveFile: (String) -> Unit,
    onRequestClearAll: () -> Unit
) {
    val blocked = state.offlineAudioBusy || state.syncBusy || state.backupBusy ||
        state.jellyfinDownloads.isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Offline audio") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 430.dp).verticalScroll(rememberScrollState())
            ) {
                Text(
                    "${state.offlineAudioFiles.size} files · ${formatAudioStorage(state.audioStorageBytes)}. " +
                        "Sorted largest first; in-progress transfers are excluded.",
                    color = Palette.secondary, style = MaterialTheme.typography.bodyMedium
                )
                if (state.offlineAudioBusy) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(9.dp))
                        Text("Updating local audio…", color = Palette.secondary)
                    }
                } else if (blocked) {
                    Spacer(Modifier.height(8.dp))
                    Text("Finish the current sync, backup, or download before changing offline storage.",
                        color = Palette.muted, style = MaterialTheme.typography.labelMedium)
                }
                if (state.offlineAudioFiles.isEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text("No offline audio yet. Download an eligible track or attach a file you own.",
                        color = Palette.muted, style = MaterialTheme.typography.bodyMedium)
                }
                state.offlineAudioFiles.forEach { file ->
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(file.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall)
                            Text(file.detail, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                color = Palette.muted, style = MaterialTheme.typography.labelSmall)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(formatAudioStorage(file.sizeBytes), color = Palette.secondary,
                            style = MaterialTheme.typography.labelSmall)
                        IconButton(
                            onClick = { onRemoveFile(file.fileName) },
                            enabled = !blocked,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.Rounded.Delete, "Remove ${file.title} from this device",
                                tint = if (blocked) Palette.muted else Palette.coral,
                                modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !state.offlineAudioBusy) { Text("Done") }
        },
        dismissButton = {
            TextButton(
                onClick = onRequestClearAll,
                enabled = state.offlineAudioFiles.isNotEmpty() && !blocked
            ) { Text("Remove all…", color = Palette.coral) }
        },
        containerColor = Palette.elevated
    )
}

@Composable
internal fun WatchCard(state: AppState, actions: ListsActions) {
    var nowMinute by rememberSaveable { mutableStateOf(LocalTime.now().get(java.time.temporal.ChronoField.MINUTE_OF_DAY)) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMinute = LocalTime.now().get(java.time.temporal.ChronoField.MINUTE_OF_DAY)
            delay(30_000)
        }
    }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).background(Palette.lilac.copy(alpha = .15f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MyLocation, null, tint = Palette.lilac, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Arrival & location watch", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (state.watchStatus.running) {
                        val fix = state.watchStatus.location
                        "${state.watchStatus.motion.label} · ${state.watchStatus.clock()}" +
                            fix?.let { " · ${"%.4f, %.4f".format(it.latitude, it.longitude)}" }.orEmpty()
                    } else {
                        "Off · ${"%02d:%02d".format(nowMinute / 60, nowMinute % 60)} now"
                    },
                    color = Palette.secondary, style = MaterialTheme.typography.bodyMedium
                )
            }
            Switch(checked = state.watchStatus.running, onCheckedChange = actions.onToggleWatch)
        }
        Spacer(Modifier.height(8.dp))
        Text("Runs quietly in the background without a persistent notification (set App battery " +
            "usage to Unrestricted for reliability). Sends a notification asking if you want to " +
            "play when you arrive at a pin — or automatically plays pre-approved pins, Home & pin " +
            "schedules, between-pins Sound Trails, and custom rules. Coordinates never leave this device.",
            color = Palette.muted, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(10.dp))
        Text("Every song plays directly inside Soundtrail — streamed from YouTube Music, your own " +
            "Jellyfin server, or local audio files you attached. Nothing is handed to another app.",
            color = Palette.muted, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun PlaylistDetailCard(
    playlist: Playlist, state: AppState, actions: ListsActions,
    onNotice: (String) -> Unit, onBack: () -> Unit
) {
    var title by rememberSaveable(playlist.id) { mutableStateOf("") }
    var artist by rememberSaveable(playlist.id) { mutableStateOf("") }
    var url by rememberSaveable(playlist.id) { mutableStateOf("") }
    var placeDraft by rememberSaveable(playlist.id, playlist.place) { mutableStateOf(playlist.place) }
    val knownPinPlaces = remember(state.pins) {
        state.pins.map { it.place.trim() }
            .filter { it.isNotBlank() && !it.equals("Somewhere special", ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(6)
    }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(playlist.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (playlist.items.isNotEmpty()) {
                IconButton(onClick = { actions.onPlayPlaylist(playlist.id) }) {
                    Icon(Icons.Rounded.PlayArrow, "Play ${playlist.name}", tint = Palette.primary)
                }
            }
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.Close, "Close ${playlist.name}", tint = Palette.muted)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = placeDraft,
                onValueChange = { placeDraft = it.take(80) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("Place for this playlist") },
                placeholder = { Text("e.g. Gym, Work, Beach") },
                leadingIcon = { Icon(Icons.Rounded.LocationOn, null, tint = Palette.primary) }
            )
            if (placeDraft.trim() != playlist.place) {
                Spacer(Modifier.width(6.dp))
                TextButton(onClick = { actions.onSetPlaylistPlace(playlist.id, placeDraft) }) {
                    Text("Save", color = Palette.primary)
                }
            }
        }
        if (knownPinPlaces.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                knownPinPlaces.forEach { pinPlace ->
                    val chosen = pinPlace.equals(placeDraft.trim(), ignoreCase = true)
                    Text(
                        pinPlace,
                        color = if (chosen) Palette.background else Palette.secondary,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (chosen) Palette.primary else Palette.elevated)
                            .clickable {
                                placeDraft = pinPlace
                                actions.onSetPlaylistPlace(playlist.id, pinPlace)
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Say “I’m on my way to ${placeDraft.trim().ifBlank { "this place" }}” on the Ask tab to play this playlist.",
            color = Palette.muted,
            style = MaterialTheme.typography.labelMedium
        )
        Spacer(Modifier.height(10.dp))
        if (playlist.items.isEmpty()) {
            Text("Empty. Add a song below — a link is optional; all music plays directly in Soundtrail.",
                color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
        }
        playlist.items.forEach { item ->
            val provider = item.url?.let(MusicLinkParser::parse)?.provider
            val isJellyfinItem = provider == MusicProvider.JELLYFIN
            val download = state.jellyfinDownloads["${playlist.id}:${item.id}"]
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProviderArtwork(
                    provider = provider ?: item.provider,
                    modifier = Modifier.size(40.dp),
                    url = item.url,
                    localFile = item.localFile,
                    shape = RoundedCornerShape(11.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            item.localFile != null -> "On device · ${item.artist.ifBlank { "local audio" }}"
                            download != null -> {
                                val percent = if (download.totalBytes > 0L) " · ${(download.receivedBytes * 100L / download.totalBytes).coerceIn(0L, 100L)}%" else ""
                                "Downloading from Jellyfin${percent}"
                            }
                            else -> item.artist.ifBlank { item.provider?.label ?: "Link not set" }
                        },
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = Palette.secondary, style = MaterialTheme.typography.labelMedium
                    )
                }
                IconButton(onClick = { actions.onPlaySong(item) }, Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.PlayArrow, "Play ${item.title}", tint = Palette.primary)
                }
                IconButton(onClick = { actions.onQueueSong(item) }, Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.QueueMusic, "Add ${item.title} to queue", tint = Palette.lilac)
                }
                when {
                    item.localFile != null -> {
                        IconButton(onClick = { actions.onRemoveOfflineAudio(playlist.id, item.id) }, Modifier.size(38.dp)) {
                            Icon(Icons.Rounded.Delete, "Remove offline copy of ${item.title}", tint = Palette.coral)
                        }
                    }
                    isJellyfinItem -> {
                        IconButton(
                            onClick = {
                                if (state.jellyfinConnected) actions.onDownloadJellyfin(playlist.id, item.id)
                                else onNotice("Connect your Jellyfin server to download this track for offline playback.")
                            },
                            enabled = download == null,
                            modifier = Modifier.size(38.dp)
                        ) {
                            if (download != null) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Palette.primary
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.Download,
                                    if (state.jellyfinConnected) "Download ${item.title} from Jellyfin for offline playback"
                                    else "Connect Jellyfin to download ${item.title}",
                                    tint = if (state.jellyfinConnected) Palette.primary else Palette.muted
                                )
                            }
                        }
                    }
                }
                IconButton(onClick = { actions.onImportAudio(playlist.id, item) }, Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.AudioFile, "Attach audio file to ${item.title}", tint = Palette.primary)
                }
                IconButton(onClick = { actions.onRemoveSong(playlist.id, item.id) }, Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.Close, "Remove ${item.title}", tint = Palette.muted)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = title, onValueChange = { title = it }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("Song title *") }
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = artist, onValueChange = { artist = it }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("Artist (optional)") }
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = url, onValueChange = { url = it }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("Jellyfin song link (optional)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done)
        )
        if (url.isNotBlank() && MusicLinkParser.parse(url) == null) {
            Spacer(Modifier.height(6.dp))
            Text("That link is not a song this app can play, so it will be ignored. Pick a song " +
                "from your Jellyfin server on the Search tab, or attach audio you own.",
                color = Palette.coral, style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(10.dp))
        PrimaryButton("Add song", {
            actions.onAddSong(playlist.id, title, artist, url)
            title = ""; artist = ""; url = ""
        }, Modifier.fillMaxWidth(), enabled = title.isNotBlank())
        Spacer(Modifier.height(8.dp))
        Text("All songs play directly in Soundtrail — add songs from a community playlist below, " +
            "stream from YouTube Music or your Jellyfin server, or tap ♪ to attach audio you own.",
            color = Palette.muted, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun AutomationRow(
    rule: AutomationRule,
    playlistName: String,
    homePlace: HomePlace? = null,
    timeRulesOnlyAtHome: Boolean = false,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onEdit: (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onEdit != null) Modifier.clickable(onClick = onEdit) else Modifier)
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(rule.name, style = MaterialTheme.typography.titleMedium,
                color = if (rule.enabled) Palette.text else Palette.muted)
            Text(rule.summary(playlistName, homePlace, timeRulesOnlyAtHome), maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = Palette.secondary, style = MaterialTheme.typography.labelMedium)
        }
        if (onEdit != null) {
            IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, "Edit ${rule.name}", tint = Palette.secondary, modifier = Modifier.size(17.dp))
            }
        }
        Switch(checked = rule.enabled, onCheckedChange = { onToggle() })
        IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.Delete, "Delete ${rule.name}", tint = Palette.muted, modifier = Modifier.size(18.dp))
        }
    }
}

internal fun AutomationRule.summary(
    playlistName: String,
    homePlace: HomePlace?,
    timeRulesOnlyAtHome: Boolean
): String {
    val homeLabel = homePlace?.label?.takeIf { it.isNotBlank() } ?: HomePlace.DEFAULT_LABEL
    val parts = buildList {
        if (daysOfWeek.isNotEmpty() && daysOfWeek.size < 7) {
            add(AutomationRule.formatDays(daysOfWeek))
        }
        if (fromMinute != null && toMinute != null) {
            add("${AutomationRule.formatTime12h(fromMinute)}–${AutomationRule.formatTime12h(toMinute)}")
        }
        when {
            onlyAtHome -> add("at $homeLabel")
            requiresHome(timeRulesOnlyAtHome) -> add("at $homeLabel")
        }
        place?.let { add("near spot (${radiusMeters.toInt()} m)") }
        activity?.let { add("while ${it.label.lowercase()}") }
        if (autoPlay) add("Auto-play")
    }
    return "▶ $playlistName · " + (parts.joinToString(" · ").ifBlank { "no conditions" })
}

private data class TimePreset(val label: String, val fromMinute: Int, val toMinute: Int)

private val timePresets = listOf(
    TimePreset("Morning", 6 * 60, 10 * 60),
    TimePreset("Afternoon", 12 * 60, 17 * 60),
    TimePreset("Evening", 17 * 60, 21 * 60),
    TimePreset("Night", 21 * 60, 1 * 60)
)

@Composable
internal fun RuleForm(
    state: AppState,
    onNotice: (String) -> Unit,
    onSave: (AutomationRule) -> Unit,
    initialRule: AutomationRule? = null,
    lockToHome: Boolean = false,
    lockToPin: mob5824.soundtrail.app.data.MusicPin? = null,
    onCancel: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lockedLocation = lockToHome || lockToPin != null
    val formKey = initialRule?.id ?: lockToPin?.id?.let { "new-pin-$it" } ?: if (lockToHome) "new-home" else "new"
    var name by rememberSaveable(formKey) { mutableStateOf(initialRule?.name.orEmpty()) }
    var playlistId by rememberSaveable(formKey) { mutableStateOf(initialRule?.playlistId.orEmpty()) }
    var menuOpen by rememberSaveable(formKey) { mutableStateOf(false) }
    var whereMode by rememberSaveable(formKey) {
        mutableStateOf(
            when {
                lockToPin != null -> "Current spot"
                lockToHome -> "Only at Home"
                initialRule?.onlyAtHome == true -> "Only at Home"
                initialRule?.place != null -> "Current spot"
                initialRule != null -> "Anywhere"
                state.homePlace != null && state.timeRulesOnlyAtHome -> "Only at Home"
                else -> "Anywhere"
            }
        )
    }
    var radius by rememberSaveable(formKey) {
        mutableStateOf((initialRule?.radiusMeters?.toInt() ?: 150).toString())
    }
    var activityName by rememberSaveable(formKey) {
        mutableStateOf(initialRule?.activity?.label ?: "Any motion")
    }
    var fromMinute by rememberSaveable(formKey) { mutableStateOf(initialRule?.fromMinute) }
    var toMinute by rememberSaveable(formKey) { mutableStateOf(initialRule?.toMinute) }
    var selectedDays by rememberSaveable(formKey) {
        mutableStateOf(initialRule?.daysOfWeek?.toList().orEmpty())
    }
    var autoPlay by rememberSaveable(formKey) { mutableStateOf(initialRule?.autoPlay ?: false) }

    if (playlistId.isBlank() && state.playlists.isNotEmpty()) playlistId = state.playlists.first().id

    fun openTimePicker(current: Int?, defaultHour: Int, onPicked: (Int) -> Unit) {
        val h = (current ?: (defaultHour * 60)) / 60
        val m = (current ?: (defaultHour * 60)) % 60
        TimePickerDialog(
            context,
            { _, pickedHour, pickedMinute -> onPicked(pickedHour * 60 + pickedMinute) },
            h,
            m,
            false
        ).show()
    }

    val daySet = selectedDays.toSet()

    Column {
        OutlinedTextField(
            value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("Schedule name *") },
            placeholder = {
                Text(
                    when {
                        lockToPin != null -> "e.g. Weekday Morning at ${lockToPin.place}"
                        lockToHome -> "e.g. Weekday Morning, Sunday Evening"
                        else -> "e.g. Morning Routine"
                    }
                )
            }
        )
        Spacer(Modifier.height(10.dp))
        Box {
            OutlinedTextField(
                value = state.playlists.firstOrNull { it.id == playlistId }?.name.orEmpty(),
                onValueChange = {}, readOnly = true, modifier = Modifier.fillMaxWidth(),
                singleLine = true, label = { Text("Playlist") },
                trailingIcon = {
                    TextButton(onClick = { menuOpen = true }) { Text("Choose", color = Palette.primary) }
                }
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (state.playlists.isEmpty()) {
                    DropdownMenuItem(text = { Text("Create a playlist first") }, onClick = { menuOpen = false })
                }
                state.playlists.forEach { playlist ->
                    DropdownMenuItem(
                        text = { Text(playlist.name) },
                        onClick = { playlistId = playlist.id; menuOpen = false }
                    )
                }
            }
        }
        if (!lockedLocation) {
            Spacer(Modifier.height(12.dp))
            Text("Where should it fire?", style = MaterialTheme.typography.labelMedium,
                color = Palette.secondary)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Anywhere", "Only at Home", "Current spot").forEach { option ->
                    val selected = whereMode == option
                    val shape = RoundedCornerShape(50)
                    Text(
                        option,
                        modifier = Modifier
                            .clip(shape)
                            .background(if (selected) Palette.primary.copy(alpha = .18f) else Palette.elevated)
                            .border(
                                1.dp,
                                if (selected) Palette.primary.copy(alpha = .7f) else Palette.border,
                                shape
                            )
                            .clickable {
                                if (option == "Current spot" && state.location == null && initialRule?.place == null) {
                                    onNotice("Find your location first (tap Locate above).")
                                } else {
                                    whereMode = option
                                }
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        color = if (selected) Palette.primary else Palette.secondary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            when (whereMode) {
                "Only at Home" -> {
                    Spacer(Modifier.height(6.dp))
                    val home = state.homePlace
                    Text(
                        if (home != null) {
                            "Fires only within ${home.radiusMeters.toInt()} m of ${home.label}."
                        } else {
                            "Set your Home location in the Home card above before saving."
                        },
                        color = if (home != null) Palette.primary else Palette.coral,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                "Current spot" -> {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = radius, onValueChange = { radius = it.take(4) }, modifier = Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text("Trigger radius in meters (20–2000)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf<Pair<String, MotionKind?>>(
                    "Any motion" to null,
                    MotionKind.WALKING.label to MotionKind.WALKING,
                    MotionKind.RUNNING.label to MotionKind.RUNNING,
                    MotionKind.DRIVING.label to MotionKind.DRIVING
                ).forEach { (label, _) ->
                    val on = activityName == label
                    Text(
                        label,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (on) Palette.lilac else Palette.elevated)
                            .clickable { activityName = label }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        color = if (on) Palette.background else Palette.secondary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("Days of week", style = MaterialTheme.typography.labelMedium, color = Palette.secondary)
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "Every day" to emptyList(),
                "Weekdays" to AutomationRule.WEEKDAYS.sorted(),
                "Weekends" to AutomationRule.WEEKENDS.sorted()
            ).forEach { (label, target) ->
                val active = (target.isEmpty() && (daySet.isEmpty() || daySet.size == 7)) ||
                    (target.isNotEmpty() && daySet == target.toSet())
                val shape = RoundedCornerShape(50)
                Text(
                    label,
                    modifier = Modifier
                        .clip(shape)
                        .background(if (active) Palette.primary.copy(alpha = .18f) else Palette.elevated)
                        .border(1.dp, if (active) Palette.primary.copy(alpha = .7f) else Palette.border, shape)
                        .clickable { selectedDays = target }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    color = if (active) Palette.primary else Palette.secondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                7 to "S", 1 to "M", 2 to "T", 3 to "W", 4 to "T", 5 to "F", 6 to "S"
            ).forEach { (isoDay, letter) ->
                val picked = daySet.isEmpty() || isoDay in daySet
                val explicitlyPicked = isoDay in daySet
                Box(
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(
                            when {
                                explicitlyPicked -> Palette.primary
                                daySet.isEmpty() -> Palette.primary.copy(alpha = .16f)
                                else -> Palette.elevated
                            }
                        )
                        .border(
                            1.dp,
                            if (picked) Palette.primary.copy(alpha = .55f) else Palette.border,
                            CircleShape
                        )
                        .clickable {
                            selectedDays = when {
                                daySet.isEmpty() -> listOf(isoDay)
                                isoDay in daySet -> (daySet - isoDay).sorted()
                                else -> {
                                    val next = daySet + isoDay
                                    if (next.size == 7) emptyList() else next.sorted()
                                }
                            }
                        }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        letter,
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            explicitlyPicked -> Palette.background
                            daySet.isEmpty() -> Palette.primary
                            else -> Palette.muted
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("Time window", style = MaterialTheme.typography.labelMedium, color = Palette.secondary)
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            timePresets.forEach { preset ->
                val active = fromMinute == preset.fromMinute && toMinute == preset.toMinute
                val shape = RoundedCornerShape(50)
                Text(
                    preset.label,
                    modifier = Modifier
                        .clip(shape)
                        .background(if (active) Palette.lilac.copy(alpha = .22f) else Palette.elevated)
                        .border(1.dp, if (active) Palette.lilac else Palette.border, shape)
                        .clickable {
                            fromMinute = preset.fromMinute
                            toMinute = preset.toMinute
                            if (name.isBlank()) name = if (lockToHome) "${preset.label} at Home" else preset.label
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    color = if (active) Palette.lilac else Palette.secondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            if (fromMinute != null || toMinute != null) {
                Text(
                    "Any time",
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Palette.elevated)
                        .clickable { fromMinute = null; toMinute = null }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    color = Palette.muted,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val fromLabel = fromMinute?.let { AutomationRule.formatTime12h(it) } ?: "Pick start"
            val toLabel = toMinute?.let { AutomationRule.formatTime12h(it) } ?: "Pick end"
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Palette.elevated)
                    .border(
                        1.dp,
                        if (fromMinute != null) Palette.primary.copy(alpha = .55f) else Palette.border,
                        RoundedCornerShape(12.dp)
                    )
                    .clickable { openTimePicker(fromMinute, 8) { fromMinute = it } }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Column {
                    Text("From", style = MaterialTheme.typography.labelSmall, color = Palette.muted)
                    Text(
                        fromLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (fromMinute != null) Palette.text else Palette.secondary
                    )
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Palette.elevated)
                    .border(
                        1.dp,
                        if (toMinute != null) Palette.primary.copy(alpha = .55f) else Palette.border,
                        RoundedCornerShape(12.dp)
                    )
                    .clickable { openTimePicker(toMinute, 10) { toMinute = it } }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Column {
                    Text("Until", style = MaterialTheme.typography.labelSmall, color = Palette.muted)
                    Text(
                        toLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (toMinute != null) Palette.text else Palette.secondary
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Palette.elevated)
                .border(
                    1.dp,
                    if (autoPlay) Palette.primary.copy(alpha = .55f) else Palette.border,
                    RoundedCornerShape(12.dp)
                )
                .clickable { autoPlay = !autoPlay }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Auto-play when triggered", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (autoPlay) "Starts playing automatically once per time window"
                    else "Sends a notification asking if you want to play",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.secondary
                )
            }
            Switch(checked = autoPlay, onCheckedChange = { autoPlay = it })
        }

        if (!lockedLocation &&
            whereMode == "Anywhere" &&
            (fromMinute != null || toMinute != null) &&
            state.timeRulesOnlyAtHome &&
            state.homePlace != null
        ) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Home time filter is active — this time window will go off only at ${state.homePlace.label}.",
                color = Palette.primary,
                style = MaterialTheme.typography.labelMedium
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onCancel != null) {
                TextButton(onClick = onCancel) {
                    Text("Cancel", color = Palette.secondary)
                }
            }
            PrimaryButton(
                if (initialRule != null) "Save changes" else "Save schedule",
                {
                    val usePin = lockToPin != null
                    val useSpot = usePin || (!lockToHome && whereMode == "Current spot")
                    val useHome = !usePin && (lockToHome || whereMode == "Only at Home")
                    val spotPoint = when {
                        lockToPin != null -> lockToPin.point
                        useSpot -> (initialRule?.place ?: state.location)
                        else -> null
                    }
                    when {
                        name.isBlank() -> onNotice("Name this schedule first.")
                        playlistId.isBlank() -> onNotice("Pick a playlist to trigger.")
                        !useSpot && !useHome && activityName == "Any motion" && fromMinute == null ->
                            onNotice("Set Home, a place, a motion, or a time window.")
                        useHome && state.homePlace == null ->
                            onNotice("Set your Home location first.")
                        useSpot && spotPoint == null ->
                            onNotice("Find your location first (tap Locate above).")
                        (fromMinute == null) != (toMinute == null) ->
                            onNotice("Pick both start and end times, or tap Any time.")
                        useSpot && !usePin && (radius.toIntOrNull()?.let { it in 20..2000 } != true) ->
                            onNotice("Radius must be 20–2000 meters.")
                        else -> onSave(
                            AutomationRule(
                                id = initialRule?.id ?: UUID.randomUUID().toString(),
                                name = name.trim().take(80),
                                playlistId = playlistId,
                                enabled = initialRule?.enabled ?: true,
                                place = spotPoint,
                                radiusMeters = radius.toIntOrNull()?.coerceIn(20, 2000)?.toDouble() ?: 150.0,
                                onlyAtHome = useHome,
                                activity = if (lockedLocation) null else MotionKind.entries.firstOrNull { it.label == activityName },
                                fromMinute = fromMinute,
                                toMinute = toMinute,
                                daysOfWeek = daySet,
                                autoPlay = autoPlay,
                                oncePerWindow = fromMinute != null && toMinute != null,
                                pinId = lockToPin?.id ?: initialRule?.pinId
                            )
                        )
                    }
                },
                Modifier.weight(1f)
            )
        }
    }
}

internal fun formatAudioStorage(bytes: Long): String {
    if (bytes < 1_024L) return "$bytes B"
    val units = listOf("KiB", "MiB", "GiB", "TiB")
    var size = bytes.toDouble()
    units.forEach { unit ->
        size /= 1_024.0
        if (size < 1_024.0 || unit == units.last()) {
            return String.format(Locale.ROOT, "%.1f %s", size, unit)
        }
    }
    return "${bytes} B"
}

private fun String.parseMinutes(): Int? {
    val parts = split(":")
    if (parts.size != 2) return null
    val h = parts[0].trim().toIntOrNull() ?: return null
    val m = parts[1].trim().toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return h * 60 + m
}
