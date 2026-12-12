package mob5824.soundtrail.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mob5824.soundtrail.app.AppState
import mob5824.soundtrail.app.integrations.TrackResult
import mob5824.soundtrail.app.integrations.YouTubeMusicCollection
import mob5824.soundtrail.app.integrations.YouTubeMusicPlaylistScope
import java.util.Locale

/**
 * Shared callbacks for searching, playing, previewing, pinning songs from, and saving public
 * YouTube Music community playlists across the Search and Lists tabs.
 */
internal data class CommunityPlaylistActions(
    val onQueryChange: (String) -> Unit,
    val onSelectScope: (YouTubeMusicPlaylistScope) -> Unit,
    val onSearch: (String) -> Unit,
    val onClear: () -> Unit,
    val onPlay: (YouTubeMusicCollection, Int) -> Unit,
    val onOpenPreview: (YouTubeMusicCollection) -> Unit,
    val onClosePreview: () -> Unit,
    val onImport: (collection: YouTubeMusicCollection, place: String, targetPlaylistId: String?) -> Unit,
    val onPinTrack: (TrackResult) -> Unit
)

/**
 * Search box, shelf scope pills (Community / All public / Featured), and status feedback for
 * finding public YouTube Music playlists.
 */
@Composable
internal fun CommunityPlaylistSearchControls(
    state: AppState,
    actions: CommunityPlaylistActions,
    description: String =
        "Search listener-made community playlists on YouTube Music — or paste a public playlist " +
            "link or ID. Play any list right away, tap one to browse or pin individual songs, or " +
            "save a snapshot linked to a place."
) {
    Text(description, color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(10.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        YouTubeMusicPlaylistScope.entries.forEach { scope ->
            val selected = state.playlistScope == scope
            val chipShape = RoundedCornerShape(50)
            Box(
                Modifier
                    .clip(chipShape)
                    .background(
                        if (selected) Palette.youTubeMusic.copy(alpha = .18f) else Palette.elevated
                    )
                    .border(
                        1.dp,
                        if (selected) Palette.youTubeMusic.copy(alpha = .6f) else Palette.border,
                        chipShape
                    )
                    .clickable { actions.onSelectScope(scope) }
                    .padding(horizontal = 13.dp, vertical = 7.dp)
            ) {
                Text(
                    scope.label,
                    color = if (selected) Palette.youTubeMusic else Palette.secondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
    Spacer(Modifier.height(11.dp))
    OutlinedTextField(
        value = state.playlistQuery,
        onValueChange = actions.onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = {
            Text(
                when (state.playlistScope) {
                    YouTubeMusicPlaylistScope.COMMUNITY -> "Community playlist, vibe, genre, or link…"
                    YouTubeMusicPlaylistScope.ALL -> "Playlist name, vibe, curator, or link…"
                    YouTubeMusicPlaylistScope.FEATURED -> "Featured playlist, genre, or artist…"
                }
            )
        },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = {
            if (state.playlistQuery.isNotEmpty() || state.playlistResults.isNotEmpty()) {
                IconButton(onClick = actions.onClear) {
                    Icon(Icons.Rounded.Close, contentDescription = "Clear playlist search")
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { actions.onSearch(state.playlistQuery) })
    )
    Spacer(Modifier.height(10.dp))
    val buttonLabel = when (state.playlistScope) {
        YouTubeMusicPlaylistScope.COMMUNITY -> "Search community playlists"
        YouTubeMusicPlaylistScope.ALL -> "Search public playlists"
        YouTubeMusicPlaylistScope.FEATURED -> "Search featured playlists"
    }
    PrimaryButton(
        buttonLabel,
        { actions.onSearch(state.playlistQuery) },
        Modifier.fillMaxWidth(),
        enabled = !state.playlistSearching && state.playlistQuery.isNotBlank()
    )
    if (state.playlistSearching) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("Searching playlists…", color = Palette.secondary)
        }
    }
    if (state.playlistSearchError != null) {
        Spacer(Modifier.height(10.dp))
        Text(
            state.playlistSearchError,
            color = Palette.coral,
            style = MaterialTheme.typography.bodyMedium
        )
    }
    if (state.playlistHasSearched &&
        !state.playlistSearching &&
        state.playlistResults.isEmpty() &&
        state.playlistSearchError == null
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            "No public playlists matched that search. Try different words or switch to All public.",
            color = Palette.secondary,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

/**
 * One community or public YouTube Music playlist result with three direct actions:
 * tap the card to preview/pin songs, tap ▶ to play immediately, or tap Save to add to Lists.
 */
@Composable
internal fun CommunityPlaylistResultRow(
    collection: YouTubeMusicCollection,
    playing: Boolean,
    importing: Boolean,
    busy: Boolean,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onSave: () -> Unit,
    saveLabel: String = "Save"
) {
    val cover = rememberYouTubeThumbnailBitmap(collection.thumbnailUrl)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.surface)
            .border(1.dp, Palette.border.copy(alpha = .4f), RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(Palette.youTubeMusic.copy(alpha = .17f)),
            contentAlignment = Alignment.Center
        ) {
            if (cover != null) {
                Image(
                    bitmap = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
            } else {
                Icon(
                    Icons.Rounded.QueueMusic,
                    contentDescription = null,
                    tint = Palette.youTubeMusic,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                collection.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium
            )
            val meta = collection.metadataLine()
            if (meta.isNotBlank()) {
                Text(
                    meta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = Palette.secondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Text(
                "Tap to browse or pin songs",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = Palette.muted,
                style = MaterialTheme.typography.labelSmall
            )
        }
        Spacer(Modifier.width(6.dp))
        if (playing) {
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        } else {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Palette.elevated)
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = "Play ${collection.title}",
                    tint = Palette.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        if (importing) {
            Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        } else {
            TextButton(onClick = onSave, enabled = !busy) {
                Text(saveLabel, color = if (busy) Palette.muted else Palette.primary)
            }
        }
    }
}

/**
 * Expandable Community Playlists discovery card used on the Lists tab (and as a standalone
 * disclosure card when needed), optionally pre-targeted at an existing playlist.
 */
@Composable
internal fun CommunityPlaylistsCard(
    state: AppState,
    actions: CommunityPlaylistActions,
    onRequestSave: (YouTubeMusicCollection) -> Unit,
    initiallyExpanded: Boolean = false,
    targetPlaylistName: String? = null
) {
    var expanded by rememberSaveable {
        mutableStateOf(
            initiallyExpanded || state.playlistResults.isNotEmpty() || state.playlistSearching
        )
    }
    val subtitle = when {
        state.playlistSearching -> "Searching…"
        state.playlistResults.isNotEmpty() ->
            "${state.playlistResults.size} ${state.playlistScope.label.lowercase(Locale.ROOT)} playlists"
        state.playlistSearchError != null -> "Couldn’t search playlists"
        targetPlaylistName != null -> "Find songs to add into $targetPlaylistName"
        else -> "Search, stream, or save listener-made playlists"
    }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .background(Palette.youTubeMusic.copy(alpha = .16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.QueueMusic,
                    contentDescription = null,
                    tint = Palette.youTubeMusic,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Community playlists", style = MaterialTheme.typography.titleLarge)
                Text(
                    subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = Palette.secondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse Community playlists" else "Expand Community playlists",
                tint = Palette.muted
            )
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            CommunityPlaylistSearchControls(state = state, actions = actions)
            if (state.playlistResults.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                SectionHeading("${state.playlistScope.label} playlists")
                state.playlistResults.forEach { collection ->
                    Spacer(Modifier.height(8.dp))
                    CommunityPlaylistResultRow(
                        collection = collection,
                        playing = state.playlistPlaying == collection.browseId,
                        importing = state.playlistImporting == collection.browseId,
                        busy = state.playlistImporting != null,
                        onOpen = { actions.onOpenPreview(collection) },
                        onPlay = { actions.onPlay(collection, 0) },
                        onSave = { onRequestSave(collection) },
                        saveLabel = if (targetPlaylistName != null) "Add" else "Save"
                    )
                }
            }
        }
    }
}

/**
 * Dialog showing all playable tracks inside a selected community playlist so the listener can
 * play the full list, start from any song, pin an individual song to the map, or save the list.
 */
@Composable
internal fun CommunityPlaylistPreviewDialog(
    state: AppState,
    actions: CommunityPlaylistActions,
    onRequestSave: (YouTubeMusicCollection) -> Unit
) {
    val collection = state.previewPlaylist ?: return
    val cover = rememberYouTubeThumbnailBitmap(collection.thumbnailUrl)
    val playingThis = state.playlistPlaying == collection.browseId
    val importingThis = state.playlistImporting == collection.browseId
    AlertDialog(
        onDismissRequest = actions.onClosePreview,
        containerColor = Palette.elevated,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Palette.youTubeMusic.copy(alpha = .18f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (cover != null) {
                        Image(
                            bitmap = cover,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                    } else {
                        Icon(
                            Icons.Rounded.QueueMusic,
                            contentDescription = null,
                            tint = Palette.youTubeMusic,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        collection.title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleLarge
                    )
                    val meta = buildList {
                        val base = collection.metadataLine()
                        if (base.isNotBlank()) add(base)
                        if (state.previewPlaylistTracks.isNotEmpty() && collection.trackCount <= 0) {
                            val count = state.previewPlaylistTracks.size
                            add("$count ${if (count == 1) "song" else "songs"}")
                        }
                    }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(
                            meta,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = Palette.secondary,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Palette.primary)
                            .clickable(enabled = !playingThis && !state.previewPlaylistLoading) {
                                actions.onPlay(collection, 0)
                            }
                            .padding(vertical = 10.dp, horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (playingThis) {
                                CircularProgressIndicator(
                                    Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Palette.background
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = Palette.background,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "Play all",
                                color = Palette.background,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Palette.surface)
                            .border(1.dp, Palette.primary.copy(alpha = .55f), RoundedCornerShape(13.dp))
                            .clickable(enabled = state.playlistImporting == null) {
                                onRequestSave(collection)
                            }
                            .padding(vertical = 10.dp, horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (importingThis) {
                                CircularProgressIndicator(
                                    Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Palette.primary
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.Bookmark,
                                    contentDescription = null,
                                    tint = Palette.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "Save to Lists",
                                color = Palette.primary,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                when {
                    state.previewPlaylistLoading -> {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Loading songs…", color = Palette.secondary)
                        }
                    }
                    state.previewPlaylistError != null -> {
                        Text(
                            state.previewPlaylistError,
                            color = Palette.coral,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    else -> {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.previewPlaylistTracks.forEachIndexed { index, track ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Palette.surface)
                                        .clickable { actions.onPlay(collection, index) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ProviderArtwork(
                                        provider = track.provider,
                                        modifier = Modifier.size(38.dp),
                                        url = track.url,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            track.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        val durationText = track.durationMs
                                            ?.takeIf { it > 0L }
                                            ?.let(::formatTrackDuration)
                                            .orEmpty()
                                        val sub = listOf(track.artist, durationText)
                                            .filter { it.isNotBlank() }
                                            .joinToString(" · ")
                                        Text(
                                            sub,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = Palette.secondary,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                    IconButton(
                                        onClick = { actions.onPlay(collection, index) },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.PlayArrow,
                                            contentDescription = "Play ${track.title}",
                                            tint = Palette.primary,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            actions.onClosePreview()
                                            actions.onPinTrack(track)
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Add,
                                            contentDescription = "Pin ${track.title} to a place",
                                            tint = Palette.primary,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = actions.onClosePreview) { Text("Close") }
        }
    )
}

/**
 * Dialog for saving a community playlist into Soundtrail's own Lists — either as a new playlist
 * (with an optional place link for "On my way", pin arrival notifications, and automations) or
 * merged additively into an existing playlist.
 */
@Composable
internal fun UseCommunityPlaylistDialog(
    collection: YouTubeMusicCollection,
    state: AppState,
    defaultTargetPlaylistId: String? = null,
    onConfirm: (place: String, targetPlaylistId: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val hasExisting = state.playlists.isNotEmpty()
    var addToExisting by rememberSaveable(collection.browseId, defaultTargetPlaylistId) {
        mutableStateOf(defaultTargetPlaylistId != null && hasExisting)
    }
    var selectedPlaylistId by rememberSaveable(collection.browseId, defaultTargetPlaylistId) {
        mutableStateOf(defaultTargetPlaylistId ?: state.playlists.firstOrNull()?.id.orEmpty())
    }
    var placeDraft by rememberSaveable(collection.browseId) { mutableStateOf("") }

    val suggestedPlaces = remember(state.pins, state.homePlace) {
        val fromHome = listOfNotNull(state.homePlace?.label?.trim()?.takeIf { it.isNotBlank() })
        val fromPins = state.pins.map { it.place.trim() }
            .filter { it.isNotBlank() && !it.equals("Somewhere special", ignoreCase = true) }
        val defaults = listOf("Home", "Gym", "Work", "Coffee shop")
        (fromHome + fromPins + defaults)
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(6)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.elevated,
        title = { Text("Save community playlist") },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    collection.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Palette.text
                )
                val meta = collection.metadataLine()
                if (meta.isNotBlank()) {
                    Text(meta, color = Palette.secondary, style = MaterialTheme.typography.labelMedium)
                }
                if (hasExisting) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            false to "New playlist",
                            true to "Add to existing"
                        ).forEach { (existingMode, label) ->
                            val selected = addToExisting == existingMode
                            val shape = RoundedCornerShape(50)
                            Box(
                                Modifier
                                    .clip(shape)
                                    .background(
                                        if (selected) Palette.primary.copy(alpha = .18f)
                                        else Palette.surface
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) Palette.primary.copy(alpha = .65f)
                                        else Palette.border,
                                        shape
                                    )
                                    .clickable { addToExisting = existingMode }
                                    .padding(horizontal = 13.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    label,
                                    color = if (selected) Palette.primary else Palette.secondary,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (addToExisting && hasExisting) {
                    Text(
                        "Choose a playlist to merge songs into (existing and offline tracks are kept):",
                        color = Palette.secondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    state.playlists.forEach { playlist ->
                        val chosen = playlist.id == selectedPlaylistId
                        val rowShape = RoundedCornerShape(12.dp)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(rowShape)
                                .background(
                                    if (chosen) Palette.primary.copy(alpha = .15f) else Palette.surface
                                )
                                .border(
                                    1.dp,
                                    if (chosen) Palette.primary.copy(alpha = .65f) else Palette.border,
                                    rowShape
                                )
                                .clickable { selectedPlaylistId = playlist.id }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(playlist.name, style = MaterialTheme.typography.titleSmall)
                                val count = "${playlist.items.size} ${if (playlist.items.size == 1) "song" else "songs"}"
                                val detail = if (playlist.place.isNotBlank()) "${playlist.place} · $count" else count
                                Text(detail, color = Palette.secondary, style = MaterialTheme.typography.labelSmall)
                            }
                            if (chosen) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = Palette.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = placeDraft,
                        onValueChange = { placeDraft = it.take(80) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Link to a place (optional)") },
                        placeholder = { Text("Gym, Home, Work, Coffee shop…") },
                        leadingIcon = { Icon(Icons.Rounded.LocationOn, null, tint = Palette.primary) }
                    )
                    if (suggestedPlaces.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            suggestedPlaces.forEach { spot ->
                                val chosen = spot.equals(placeDraft.trim(), ignoreCase = true)
                                Text(
                                    spot,
                                    color = if (chosen) Palette.background else Palette.secondary,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (chosen) Palette.primary else Palette.surface)
                                        .clickable {
                                            placeDraft = if (chosen) "" else spot
                                        }
                                        .padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Linking a place lets “I’m on my way to …” and pin arrival alerts use this " +
                            "playlist automatically. Saved songs are a local snapshot; later edits " +
                            "to the YouTube playlist are not followed.",
                        color = Palette.muted,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val targetId = if (addToExisting && hasExisting) {
                        selectedPlaylistId.takeIf { it.isNotBlank() }
                    } else null
                    val place = if (targetId == null) placeDraft.trim() else ""
                    onConfirm(place, targetId)
                },
                enabled = state.playlistImporting == null && (!addToExisting || selectedPlaylistId.isNotBlank())
            ) {
                Text(
                    if (addToExisting && hasExisting) "Add songs" else "Save playlist",
                    color = Palette.primary,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun formatTrackDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
}
