package tech.egrie.soundtrail.ui

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.PaddingValues
import tech.egrie.soundtrail.AppState
import tech.egrie.soundtrail.sync.CloudSyncService
import tech.egrie.soundtrail.sync.SessionPolicy
import tech.egrie.soundtrail.integrations.JellyfinCollection
import tech.egrie.soundtrail.integrations.JellyfinRef
import tech.egrie.soundtrail.integrations.MusicProvider
import tech.egrie.soundtrail.integrations.MusicSearchFilter
import tech.egrie.soundtrail.integrations.SongInfo
import tech.egrie.soundtrail.integrations.TrackResult
import tech.egrie.soundtrail.integrations.YouTubeMusicCollection
import tech.egrie.soundtrail.data.AppSettingsPolicy
import tech.egrie.soundtrail.data.ManagedBackupStatus
import tech.egrie.soundtrail.data.ManagedBackupStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun MusicSearchScreen(
    state: AppState, onSearch: (String) -> Unit,
    onConnect: () -> Unit, onSelectTrack: (TrackResult) -> Unit, onPlayTrack: (TrackResult) -> Unit,
    onSearchPlaylists: (String) -> Unit, onImportPlaylist: (YouTubeMusicCollection) -> Unit,
    onClearPlaylistSearch: () -> Unit,
    onLookup: (String, String) -> Unit, onSelectLookup: (SongInfo) -> Unit,
    onSelectProvider: (MusicProvider) -> Unit,
    onSelectFilter: (MusicSearchFilter) -> Unit,
    onOpenCollection: (JellyfinCollection) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var lookupArtist by rememberSaveable { mutableStateOf("") }
    var lookupTitle by rememberSaveable { mutableStateOf("") }
    var hasSearched by rememberSaveable { mutableStateOf(false) }
    var hasLookedUp by rememberSaveable { mutableStateOf(false) }
    var lookupExpanded by rememberSaveable { mutableStateOf(false) }
    fun search() { hasSearched = query.isNotBlank(); onSearch(query) }
    fun lookUp() {
        hasLookedUp = lookupArtist.isNotBlank() && lookupTitle.isNotBlank()
        lookupExpanded = true
        onLookup(lookupArtist, lookupTitle)
    }

    var playlistFinderOpen by rememberSaveable { mutableStateOf(false) }
    var playlistQuery by rememberSaveable { mutableStateOf("") }

    val provider = state.searchProvider
    val accent = when (provider) {
        MusicProvider.JELLYFIN -> Palette.jellyfin
        MusicProvider.YOUTUBE_MUSIC -> Palette.youTubeMusic
    }
    val connected = state.jellyfinConnected

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(Modifier.height(18.dp))
            BrandHeader()
            Spacer(Modifier.height(20.dp))
            Eyebrow("SEARCH MUSIC")
            Spacer(Modifier.height(5.dp))
            Text("Find a song", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(4.dp))
            Text("Search YouTube Music or the Jellyfin server you run yourself.",
                style = MaterialTheme.typography.bodyMedium, color = Palette.secondary)
            Spacer(Modifier.height(14.dp))
            SurfaceCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(34.dp).background(accent.copy(alpha = .17f), CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("Search music", style = MaterialTheme.typography.titleLarge)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProviderChoiceChip("YouTube Music", provider == MusicProvider.YOUTUBE_MUSIC, Palette.youTubeMusic) {
                        onSelectProvider(MusicProvider.YOUTUBE_MUSIC)
                    }
                    ProviderChoiceChip("Jellyfin", provider == MusicProvider.JELLYFIN, Palette.jellyfin) {
                        onSelectProvider(MusicProvider.JELLYFIN)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MusicSearchFilter.entries.forEach { filter ->
                        ProviderChoiceChip(filter.label, state.searchFilter == filter, accent) {
                            onSelectFilter(filter)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (provider == MusicProvider.JELLYFIN && !connected) {
                    Text("Connect the Jellyfin server you run yourself to search its music library.",
                        color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(14.dp))
                    PrimaryButton("Connect Jellyfin", onConnect, Modifier.fillMaxWidth())
                } else {
                    val description = when (provider) {
                        MusicProvider.YOUTUBE_MUSIC ->
                            "Searches YouTube Music through public endpoints. No sign-in, no account. " +
                                "Results play directly in Soundtrail."
                        MusicProvider.JELLYFIN ->
                            "Searches the music library on the server you connected. What comes back is " +
                                "only what that server lets your account read, and every result plays here."
                    }
                    Text(description, color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
                    if (state.searchFilter != MusicSearchFilter.SONG) {
                        Spacer(Modifier.height(8.dp))
                        Text(filterHint(provider, state.searchFilter),
                            color = Palette.muted, style = MaterialTheme.typography.labelMedium)
                    }
                    Spacer(Modifier.height(13.dp))
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(filterPlaceholder(state.searchFilter)) }, singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() })
                    )
                    Spacer(Modifier.height(11.dp))
                    PrimaryButton(
                        if (provider == MusicProvider.YOUTUBE_MUSIC) "Search YouTube Music" else "Search Jellyfin",
                        { search() }, Modifier.fillMaxWidth(),
                        enabled = !state.searching && query.isNotBlank()
                    )
                }
            }
            if (state.searching) {
                Spacer(Modifier.height(19.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Finding tracks…", color = Palette.secondary)
                }
            }
            if (state.searchError != null) {
                Spacer(Modifier.height(14.dp))
                Text(state.searchError, color = Palette.coral, style = MaterialTheme.typography.bodyMedium)
            }
            if (state.results.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                SectionHeading(if (state.searchFilter == MusicSearchFilter.SONG) "Tracks"
                    else "${state.searchFilter.label}’ songs")
                Spacer(Modifier.height(4.dp))
            } else if (state.searchCollections.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                SectionHeading(state.searchFilter.label)
                Spacer(Modifier.height(4.dp))
            } else if (hasSearched && !state.searching && state.searchError == null &&
                (connected || provider == MusicProvider.YOUTUBE_MUSIC)) {
                Spacer(Modifier.height(14.dp))
                Text(emptySearchMessage(state.searchFilter), color = Palette.secondary)
            }
        }
        items(state.searchCollections, key = { it.id }) { collection ->
            CollectionRow(collection, state.searchFilter) { onOpenCollection(collection) }
        }
        items(state.results, key = { it.url }) { track ->
            TrackRow(
                track,
                onPin = { onSelectTrack(track) },
                // Every row is a song on the listener's own server, so every row plays here.
                onPlay = { onPlayTrack(track) }
            )
        }
        item {
            SurfaceCard(Modifier.fillMaxWidth()) {
                val lookupSummary = when {
                    state.lookupSearching -> "Searching…"
                    state.lookupResults.isNotEmpty() -> "${state.lookupResults.size} matches"
                    state.lookupError != null -> "Couldn’t complete lookup"
                    else -> "Find a track by artist and title"
                }
                DisclosureHeader(
                    title = "Song lookup",
                    subtitle = lookupSummary,
                    icon = Icons.Rounded.Cloud,
                    accent = Palette.lilac,
                    expanded = lookupExpanded,
                    onToggle = { lookupExpanded = !lookupExpanded }
                )
                if (lookupExpanded) {
                    Spacer(Modifier.height(10.dp))
                    Text("TheAudioDB's free metadata API: no account, no key, nothing stored. It " +
                        "answers with a song's exact title, artist, album, genre and mood tags — " +
                        "never with audio, and never with a link this app could play.",
                        color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = lookupArtist, onValueChange = { lookupArtist = it },
                            modifier = Modifier.weight(1f), singleLine = true,
                            label = { Text("Artist") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                        )
                        OutlinedTextField(
                            value = lookupTitle, onValueChange = { lookupTitle = it },
                            modifier = Modifier.weight(1f), singleLine = true,
                            label = { Text("Song title") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onSearch = { lookUp() })
                        )
                    }
                    Spacer(Modifier.height(9.dp))
                    PrimaryButton("Look up song", { lookUp() }, Modifier.fillMaxWidth(),
                        enabled = !state.lookupSearching &&
                            lookupArtist.isNotBlank() && lookupTitle.isNotBlank())
                    if (state.lookupSearching) {
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text("Searching…", color = Palette.secondary)
                        }
                    }
                    if (state.lookupError != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(state.lookupError, color = Palette.coral,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    if (hasLookedUp && !state.lookupSearching && state.lookupResults.isEmpty() &&
                        state.lookupError == null) {
                        Spacer(Modifier.height(10.dp))
                        Text("No song found. Check the spelling or try another search.",
                            color = Palette.secondary)
                    }
                }
                if (state.lookupResults.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    SectionHeading("Matches")
                }
            }
        }
        items(state.lookupResults, key = { "${it.title}|${it.artist}|${it.album}" }) { song ->
            LookupRow(song) { onSelectLookup(song) }
        }
        item {
            SurfaceCard(Modifier.fillMaxWidth()) {
                val summary = when {
                    state.playlistSearching -> "Searching…"
                    state.playlistResults.isNotEmpty() -> "${state.playlistResults.size} playlists"
                    state.playlistSearchError != null -> "Couldn’t search playlists"
                    else -> "Copy a YouTube Music playlist into yours"
                }
                DisclosureHeader(
                    title = "YouTube Music playlists",
                    subtitle = summary,
                    icon = Icons.Rounded.QueueMusic,
                    accent = Palette.youTubeMusic,
                    expanded = playlistFinderOpen,
                    onToggle = {
                        playlistFinderOpen = !playlistFinderOpen
                        if (!playlistFinderOpen) onClearPlaylistSearch()
                    }
                )
                if (playlistFinderOpen) {
                    Spacer(Modifier.height(10.dp))
                    Text("Search public YouTube Music playlists and copy one into a playlist of " +
                        "your own. Every song lands here as an ordinary track, so it plays in the " +
                        "app and syncs like any other. The copy is a snapshot: later changes to " +
                        "the YouTube playlist are not followed.",
                        color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = playlistQuery, onValueChange = { playlistQuery = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text("Playlist name or artist") },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { onSearchPlaylists(playlistQuery) }
                        )
                    )
                    Spacer(Modifier.height(9.dp))
                    PrimaryButton(
                        "Find playlists", { onSearchPlaylists(playlistQuery) },
                        Modifier.fillMaxWidth(),
                        enabled = !state.playlistSearching && playlistQuery.isNotBlank()
                    )
                    if (state.playlistSearching) {
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text("Searching playlists…", color = Palette.secondary)
                        }
                    }
                    if (state.playlistSearchError != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(state.playlistSearchError, color = Palette.coral,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    if (state.playlistResults.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        SectionHeading("Playlists")
                    }
                    state.playlistResults.forEach { collection ->
                        Spacer(Modifier.height(8.dp))
                        PlaylistResultRow(
                            collection = collection,
                            importing = state.playlistImporting == collection.browseId,
                            busy = state.playlistImporting != null,
                            onImport = { onImportPlaylist(collection) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * One findable YouTube Music playlist, with the import action beside it.
 *
 * Importing is a network round trip that then writes to the playlist store, so the row shows its
 * own progress and every other row is disabled meanwhile — two imports racing would interleave
 * their writes into the same store.
 */
@Composable
private fun PlaylistResultRow(
    collection: YouTubeMusicCollection,
    importing: Boolean,
    busy: Boolean,
    onImport: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.surface)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(40.dp).background(Palette.youTubeMusic.copy(alpha = .17f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.QueueMusic, null, tint = Palette.youTubeMusic,
                modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(collection.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
            if (collection.author.isNotBlank()) {
                Text(collection.author, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = Palette.secondary, style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(Modifier.width(8.dp))
        if (importing) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            TextButton(onClick = onImport, enabled = !busy) { Text("Import") }
        }
    }
}

@Composable
private fun DisclosureHeader(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(34.dp).background(accent.copy(alpha = .15f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = Palette.muted, style = MaterialTheme.typography.labelMedium)
        }
        Icon(
            if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = if (expanded) "Collapse $title" else "Expand $title",
            tint = Palette.muted
        )
    }
}

@Composable
private fun LookupRow(song: SongInfo, onUse: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.surface)
            .clickable(onClick = onUse).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF3A2F4A), Color(0xFF7A6B9B)))),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Cloud, null, tint = Palette.text, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
            Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = Palette.secondary)
            val detail = listOf(song.album, song.genre, song.mood)
                .filter(String::isNotBlank).joinToString(" · ")
            if (detail.isNotBlank()) {
                Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium, color = Palette.muted)
            }
            Text("Metadata only — tap to start a pin with these details, then choose the song " +
                "from your Jellyfin server.",
                style = MaterialTheme.typography.labelMedium, color = Palette.muted)
        }
        Icon(Icons.Rounded.Add, contentDescription = "Use details for ${song.title}", tint = Palette.primary)
        Spacer(Modifier.width(5.dp))
    }
}

/**
 * What the filter will actually produce on this provider, said plainly before the search runs.
 *
 * The two providers genuinely differ — YouTube Music returns songs either way, Jellyfin returns
 * the library's own collection — so saying so afterwards, in an empty state, would be too late.
 */
internal fun filterHint(provider: MusicProvider, filter: MusicSearchFilter): String = when {
    filter == MusicSearchFilter.SONG -> ""
    provider == MusicProvider.YOUTUBE_MUSIC ->
        "YouTube Music has no sign-in here, so this returns the ${filter.singular}’s songs rather " +
            "than a page you cannot open."
    else -> "This finds ${filter.label.lowercase()} in your library. Open one on your server to " +
        "browse what is inside it."
}

internal fun filterPlaceholder(filter: MusicSearchFilter): String = when (filter) {
    MusicSearchFilter.SONG -> "Song, artist, or album"
    MusicSearchFilter.ARTIST -> "Artist name"
    MusicSearchFilter.ALBUM -> "Album name"
}

internal fun emptySearchMessage(filter: MusicSearchFilter): String = when (filter) {
    MusicSearchFilter.SONG -> "No songs found. Try another search."
    MusicSearchFilter.ARTIST -> "No artists found. Try another search."
    MusicSearchFilter.ALBUM -> "No albums found. Try another search."
}

/**
 * One artist or album from a Jellyfin library.
 *
 * There is no play button because a collection has no stream: the honest action is to open it on
 * the server that holds it, which is what this row offers.
 */
@Composable
private fun CollectionRow(
    collection: JellyfinCollection,
    filter: MusicSearchFilter,
    onOpen: () -> Unit
) {
    val cover = rememberCoverBitmap(url = JellyfinRef.link(collection.id)?.url)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.surface)
            .clickable(onClick = onOpen).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
                .background(Palette.jellyfin.copy(alpha = .16f)),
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
                    if (filter == MusicSearchFilter.ARTIST) Icons.Rounded.Person else Icons.Rounded.Album,
                    null, tint = Palette.jellyfin, modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(collection.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
            val detail = listOf(
                collection.subtitle,
                if (collection.trackCount > 0) "${collection.trackCount} tracks" else ""
            ).filter { it.isNotBlank() }.joinToString(" · ")
            if (detail.isNotBlank()) {
                Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium, color = Palette.secondary)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text("Open", color = Palette.jellyfin, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ProviderChoiceChip(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    val bg = if (selected) accent.copy(alpha = .18f) else Palette.elevated
    val border = if (selected) accent.copy(alpha = .55f) else Palette.border
    val text = if (selected) accent else Palette.secondary
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(bg)
            .border(1.dp, border, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(label, color = text, style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * The managed-backup card's state and the four things it can do. Bundled so the Connect screen's
 * already-long parameter list gains one argument rather than five.
 */
internal data class ManagedBackupControls(
    val status: ManagedBackupStatus,
    val onBackupNow: () -> Unit,
    val onRestore: (String) -> Unit,
    val onToggleEnabled: (Boolean) -> Unit,
    val onDeleteAll: () -> Unit
)

@Composable
internal fun ConnectionsScreen(
    state: AppState,
    onConnectJellyfin: (String, String, String) -> Unit, onDisconnectJellyfin: () -> Unit,
    onOpenJellyfin: () -> Unit,
    onOpenYouTubeMusicSearch: () -> Unit = {},
    onSetYouTubePreferredClient: (String) -> Unit = {},
    backupBusy: Boolean, onExportBackup: () -> Unit, onImportBackup: () -> Unit,
    managedBackups: ManagedBackupControls,
    syncBusy: Boolean,
    onCreateCloudSyncAccount: (String, String, String) -> Unit,
    onSignInCloudSync: (String, String, String) -> Unit,
    onUnlockCloudSync: (String) -> Unit,
    onSyncCloudData: () -> Unit,
    /** Gated on the device's own unlock by the activity, because it re-displays a stored key. */
    onShowCloudRecoveryKey: () -> Unit,
    /** Hands the key to the activity, which is what can mark a clipboard entry sensitive. */
    onCopyRecoveryKey: (String) -> Unit,
    onForgetCloudRecoveryKey: () -> Unit,
    onDismissCloudRecoveryKey: () -> Unit,
    onSetCloudSyncAutoEnabled: (Boolean) -> Unit,
    onLoadSyncSessions: () -> Unit,
    onSignOutSyncSession: (String) -> Unit,
    onChangeSyncPassword: (String, String, String) -> Unit,
    onRepushSyncJournal: () -> Unit,
    onDisconnectCloudSync: () -> Unit,
    onDeleteCloudSyncAccount: () -> Unit,
    onSetListenBrainzEnabled: (Boolean) -> Unit,
    onSetListenBrainzNowPlaying: (Boolean) -> Unit = {},
    onSaveListenBrainzToken: (String) -> Unit,
    onClearListenBrainzPending: () -> Unit = {},
    onDisconnectListenBrainz: () -> Unit,
    onSetShowAlbumCovers: (Boolean) -> Unit = {}
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(18.dp))
        BrandHeader()
        Spacer(Modifier.height(20.dp))
        Eyebrow("YOUR SERVICES")
        Spacer(Modifier.height(5.dp))
        Text("Connections", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(4.dp))
        Text("YouTube Music works out of the box with no account. Connect a Jellyfin server you " +
            "run yourself for your own library. Pins and playlists stay on this device unless " +
            "you enable optional, end-to-end encrypted sync.",
            color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))

        YouTubeMusicSettingsCard(
            preferredClient = state.youTubePreferredClient,
            onSetPreferredClient = onSetYouTubePreferredClient,
            onOpenYouTubeMusicSearch = onOpenYouTubeMusicSearch
        )
        Spacer(Modifier.height(13.dp))
        JellyfinSettingsCard(
            state = state,
            onConnectJellyfin = onConnectJellyfin,
            onDisconnectJellyfin = onDisconnectJellyfin,
            onOpenJellyfin = onOpenJellyfin
        )
        Spacer(Modifier.height(13.dp))
        AlbumCoversSettingsCard(
            showAlbumCovers = state.showAlbumCovers,
            onSetShowAlbumCovers = onSetShowAlbumCovers
        )
        Spacer(Modifier.height(13.dp))
        CloudSyncSettingsCard(
            state = state,
            syncBusy = syncBusy,
            onCreateCloudSyncAccount = onCreateCloudSyncAccount,
            onSignInCloudSync = onSignInCloudSync,
            onUnlockCloudSync = onUnlockCloudSync,
            onSyncCloudData = onSyncCloudData,
            onShowCloudRecoveryKey = onShowCloudRecoveryKey,
            onCopyRecoveryKey = onCopyRecoveryKey,
            onForgetCloudRecoveryKey = onForgetCloudRecoveryKey,
            onDismissCloudRecoveryKey = onDismissCloudRecoveryKey,
            onSetCloudSyncAutoEnabled = onSetCloudSyncAutoEnabled,
            onLoadSyncSessions = onLoadSyncSessions,
            onSignOutSyncSession = onSignOutSyncSession,
            onChangeSyncPassword = onChangeSyncPassword,
            onRepushSyncJournal = onRepushSyncJournal,
            onDisconnectCloudSync = onDisconnectCloudSync,
            onDeleteCloudSyncAccount = onDeleteCloudSyncAccount
        )
        Spacer(Modifier.height(13.dp))
        BackupSettingsCard(
            backupBusy = backupBusy,
            onExportBackup = onExportBackup,
            onImportBackup = onImportBackup,
            managedBackups = managedBackups
        )
        Spacer(Modifier.height(13.dp))
        ListenBrainzSettingsCard(
            state = state,
            onSetListenBrainzEnabled = onSetListenBrainzEnabled,
            onSetListenBrainzNowPlaying = onSetListenBrainzNowPlaying,
            onSaveListenBrainzToken = onSaveListenBrainzToken,
            onClearListenBrainzPending = onClearListenBrainzPending,
            onDisconnectListenBrainz = onDisconnectListenBrainz
        )
        Spacer(Modifier.height(13.dp))
        PrivacySummaryCard()
        Spacer(Modifier.height(27.dp))
    }
}

@Composable
internal fun YouTubeMusicSettingsCard(
    preferredClient: String,
    onSetPreferredClient: (String) -> Unit,
    onOpenYouTubeMusicSearch: () -> Unit,
    initiallyExpanded: Boolean = false
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    val selectedOption = AppSettingsPolicy.youTubeClientOption(preferredClient)
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                expanded = !expanded
            }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(43.dp).background(Palette.youTubeMusic.copy(alpha = .18f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MusicNote, null, tint = Palette.youTubeMusic)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("YouTube Music", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Built-in · Ready without an account · ${selectedOption.label}",
                    color = Palette.youTubeMusic,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Icon(Icons.Rounded.Check, "Ready", tint = Palette.youTubeMusic)
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse YouTube Music" else "About YouTube Music",
                tint = Palette.muted
            )
        }
        if (expanded) {
            Spacer(Modifier.height(13.dp))
            Text(
                "Search, stream, import public playlists, and pin songs directly from YouTube " +
                    "Music without signing in or installing another app. Playback stays inside " +
                    "Soundtrail.",
                color = Palette.secondary, style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(12.dp))
            Text("Preferred stream client", style = MaterialTheme.typography.labelMedium, color = Palette.muted)
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppSettingsPolicy.youTubeClientOptions.forEach { option ->
                    val chosen = option.key == selectedOption.key
                    val chipShape = RoundedCornerShape(50)
                    Text(
                        option.label,
                        color = if (chosen) Palette.youTubeMusic else Palette.text,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .clip(chipShape)
                            .background(
                                if (chosen) Palette.youTubeMusic.copy(alpha = .18f)
                                else Palette.elevated
                            )
                            .border(
                                1.dp,
                                if (chosen) Palette.youTubeMusic.copy(alpha = .7f)
                                else Palette.border,
                                chipShape
                            )
                            .clickable { onSetPreferredClient(option.key) }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(selectedOption.summary, color = Palette.muted, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(13.dp))
            PrimaryButton("Search YouTube Music", onOpenYouTubeMusicSearch, Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun JellyfinSettingsCard(
    state: AppState,
    onConnectJellyfin: (String, String, String) -> Unit,
    onDisconnectJellyfin: () -> Unit,
    onOpenJellyfin: () -> Unit,
    initiallyExpanded: Boolean = false
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    var jellyfinServer by rememberSaveable(state.jellyfinServer) { mutableStateOf(state.jellyfinServer) }
    var jellyfinUser by rememberSaveable(state.jellyfinName) { mutableStateOf(state.jellyfinName) }
    var jellyfinPassword by rememberSaveable { mutableStateOf("") }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                expanded = !expanded
            }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(43.dp).background(Palette.jellyfin.copy(alpha = .18f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Dns, null, tint = Palette.jellyfin)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Jellyfin", style = MaterialTheme.typography.titleLarge)
                Text(
                    when {
                        state.jellyfinConnected -> "Connected"
                        state.connectingJellyfin -> "Connecting…"
                        else -> "Tap to set up"
                    },
                    color = if (state.jellyfinConnected) Palette.jellyfin else Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (state.jellyfinConnected) Icon(Icons.Rounded.Check, "Connected", tint = Palette.jellyfin)
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse Jellyfin" else "Set up Jellyfin",
                tint = Palette.muted
            )
        }
        if (expanded) {
            Spacer(Modifier.height(15.dp))
            if (state.jellyfinConnected) {
                Text(
                    state.jellyfinServerName.ifBlank { "Your server" } +
                        if (state.jellyfinName.isBlank()) "" else " · signed in as ${state.jellyfinName}",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(4.dp))
                Text(state.jellyfinServer, color = Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Text("Search and stream this library, or download eligible tracks to this device " +
                    "for offline playback. The server checks download permissions; Soundtrail never " +
                    "changes your library, and audio files are not cloud-synced.",
                    color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(13.dp))
                PrimaryButton("Open Jellyfin  ↗", onOpenJellyfin, Modifier.fillMaxWidth())
                TextButton(onClick = onDisconnectJellyfin) {
                    Text("Disconnect on this device", color = Palette.coral)
                }
            } else {
                Text("Point Soundtrail at the Jellyfin server you run yourself to search, stream, " +
                    "and download eligible tracks for offline play. Jellyfin enforces your account's " +
                    "permissions; Soundtrail never changes items in the library.",
                    color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(13.dp))
                OutlinedTextField(
                    value = jellyfinServer, onValueChange = { jellyfinServer = it.trim().take(200) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Server address") },
                    placeholder = { Text("http://192.168.1.20:8096") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = jellyfinUser, onValueChange = { jellyfinUser = it.trim().take(80) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Jellyfin username") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = jellyfinPassword, onValueChange = { jellyfinPassword = it.take(200) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Jellyfin password") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password, imeAction = ImeAction.Done
                    )
                )
                Spacer(Modifier.height(12.dp))
                PrimaryButton(
                    if (state.connectingJellyfin) "Connecting…" else "Connect Jellyfin",
                    { onConnectJellyfin(jellyfinServer, jellyfinUser, jellyfinPassword) },
                    Modifier.fillMaxWidth(),
                    enabled = !state.connectingJellyfin && jellyfinServer.isNotBlank() &&
                        jellyfinUser.isNotBlank() && jellyfinPassword.isNotEmpty()
                )
                Text("The password goes only to that server and is never stored; Jellyfin returns " +
                    "an access token instead, kept encrypted with Android Keystore. Servers on " +
                    "your own network usually speak plain http://.",
                    style = MaterialTheme.typography.labelMedium, color = Palette.muted)
            }
        }
    }
}

@Composable
internal fun AlbumCoversSettingsCard(
    showAlbumCovers: Boolean,
    onSetShowAlbumCovers: (Boolean) -> Unit
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(43.dp).background(Palette.primary.copy(alpha = .15f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Album, null, tint = Palette.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Album covers", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (showAlbumCovers) "Shown on pins, search, playlists, and playback"
                    else "Off · source icons only",
                    color = if (showAlbumCovers) Palette.primary else Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Switch(checked = showAlbumCovers, onCheckedChange = onSetShowAlbumCovers)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Load cover art from each track's own source — YouTube Music thumbnails, your " +
                "Jellyfin server, or embedded tags in local audio files. Cached in memory " +
                "only; turn off to save data and make no cover requests.",
            color = Palette.secondary,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
internal fun CloudSyncSettingsCard(
    state: AppState,
    syncBusy: Boolean,
    onCreateCloudSyncAccount: (String, String, String) -> Unit,
    onSignInCloudSync: (String, String, String) -> Unit,
    onUnlockCloudSync: (String) -> Unit,
    onSyncCloudData: () -> Unit,
    onShowCloudRecoveryKey: () -> Unit,
    onCopyRecoveryKey: (String) -> Unit,
    onForgetCloudRecoveryKey: () -> Unit,
    onDismissCloudRecoveryKey: () -> Unit,
    onSetCloudSyncAutoEnabled: (Boolean) -> Unit,
    onLoadSyncSessions: () -> Unit,
    onSignOutSyncSession: (String) -> Unit,
    onChangeSyncPassword: (String, String, String) -> Unit,
    onRepushSyncJournal: () -> Unit,
    onDisconnectCloudSync: () -> Unit,
    onDeleteCloudSyncAccount: () -> Unit
) {
    // When the user has no saved server, pre-fill the field with the default public server so
    // that sign-up and sign-in just work; self-hosters overwrite it with their own URL.
    var syncServer by rememberSaveable(state.syncServer) {
        mutableStateOf(state.syncServer.ifBlank { CloudSyncService.DEFAULT_SYNC_SERVER })
    }
    var syncEmail by rememberSaveable(state.syncEmail) { mutableStateOf(state.syncEmail) }
    var syncPassword by remember { mutableStateOf("") }
    var syncRecoveryInput by remember { mutableStateOf("") }
    var confirmDeleteCloudAccount by remember { mutableStateOf(false) }
    var passwordCurrent by remember { mutableStateOf("") }
    var passwordNext by remember { mutableStateOf("") }
    var passwordConfirm by remember { mutableStateOf("") }
    // The device list is fetched rather than cached: sessions are created and revoked by other
    // devices, so a stored copy would be a claim about now that this screen cannot keep.
    LaunchedEffect(state.syncConnected) {
        if (state.syncConnected) onLoadSyncSessions()
    }
    // Clearing the password fields only on success keeps them open after a refusal, which is what
    // "that is not your current password" needs: the form is still there to correct.
    LaunchedEffect(state.syncPasswordDone) {
        if (state.syncPasswordDone > 0L) {
            passwordCurrent = ""
            passwordNext = ""
            passwordConfirm = ""
        }
    }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(43.dp).background(Palette.lilac.copy(alpha = .17f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Cloud, null, tint = Palette.lilac)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Cloud sync", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (state.syncConnected) {
                        "Connected · ${state.syncEmail}${if (state.syncUsingCustomServer) " · self-hosted" else " · public server"}"
                    } else {
                        "Default public server · self-host your own anytime"
                    },
                    color = if (state.syncConnected) Palette.primary else Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (syncBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        Spacer(Modifier.height(13.dp))
        Text(
            "Sync pins, playlists, automations, edits, and deletions between devices. Out of " +
                "the box the app connects to the public Soundtrail server " +
                "(${CloudSyncService.DEFAULT_SYNC_SERVER.removePrefix("https://")}). You can instead point it at " +
                "your own self-hosted server by changing the URL below. Library data is " +
                "encrypted on this device; the server stores ciphertext plus account metadata. " +
                "The recovery key is yours alone. A password reset cannot restore synced data " +
                "without that key.",
            color = Palette.secondary, style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(13.dp))
        if (!state.syncConnected) {
            OutlinedTextField(
                value = syncServer, onValueChange = { syncServer = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Sync server URL (HTTPS)") },
                placeholder = { Text(CloudSyncService.DEFAULT_SYNC_SERVER) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)
            )
            Spacer(Modifier.height(4.dp))
            Row {
                TextButton(
                    onClick = { syncServer = CloudSyncService.DEFAULT_SYNC_SERVER },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text("Use public server", color = Palette.lilac, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "Self-hosters: replace with your own server's HTTPS URL.",
                    color = Palette.muted,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = syncEmail, onValueChange = { syncEmail = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Account email") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = syncPassword, onValueChange = { syncPassword = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Account password") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
            )
            Spacer(Modifier.height(6.dp))
            Text("Use a unique password (10–128 characters). The server stores a salted scrypt hash, never your plaintext password.",
                color = Palette.muted, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(11.dp))
            PrimaryButton(
                if (syncBusy) "Creating account…" else "Create account and recovery key",
                onClick = {
                    onCreateCloudSyncAccount(syncServer, syncEmail, syncPassword)
                    syncPassword = ""
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !syncBusy && syncServer.isNotBlank() && syncEmail.isNotBlank() && syncPassword.isNotBlank()
            )
            Spacer(Modifier.height(5.dp))
            TextButton(
                onClick = {
                    onSignInCloudSync(syncServer, syncEmail, syncPassword)
                    syncPassword = ""
                }, enabled = !syncBusy && syncServer.isNotBlank() && syncEmail.isNotBlank() && syncPassword.isNotBlank()
            ) { Text("Already have an account? Sign in", color = Palette.lilac) }
        } else {
            Text(
                if (state.syncUsingCustomServer)
                    "Self-hosted server: ${state.syncEffectiveServer}"
                else
                    "Public server: ${state.syncEffectiveServer}",
                color = Palette.muted, style = MaterialTheme.typography.labelMedium
            )
            if (state.syncLastSyncAt > 0L) {
                Spacer(Modifier.height(4.dp))
                Text("Last synced ${formatSyncTime(state.syncLastSyncAt)}",
                    color = Palette.muted, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
            } else {
                Spacer(Modifier.height(4.dp))
            }
            val syncStatus = when {
                syncBusy -> if (state.syncPendingChanges > 0) "Syncing · ${state.syncPendingChanges} changes in the local queue" else "Syncing your library…"
                state.syncFailed -> if (state.syncPendingChanges > 0) "Sync failed · ${state.syncPendingChanges} local changes remain queued" else "Sync failed · retry to check the server"
                state.syncLastSyncAt == 0L -> "First sync will merge this device's library with the server."
                state.syncPendingChanges > 0 -> "${state.syncPendingChanges} ${if (state.syncPendingChanges == 1) "change" else "changes"} waiting to sync"
                else -> "All changes are synced on this device."
            }
            Text(syncStatus, color = if (state.syncFailed) Palette.coral else Palette.muted,
                style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(7.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Sync automatically when Soundtrail opens", style = MaterialTheme.typography.titleMedium)
                    Text("It will not sync in the background while the app is closed.",
                        color = Palette.muted, style = MaterialTheme.typography.labelMedium)
                }
                Switch(checked = state.syncAutoEnabled, onCheckedChange = onSetCloudSyncAutoEnabled)
            }
            state.syncError?.let { error ->
                Spacer(Modifier.height(5.dp))
                Text(if (state.syncFailed) "Sync failed: $error" else "Sync notice: $error",
                    color = if (state.syncFailed) Palette.coral else Palette.secondary,
                    style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(8.dp))
            if (state.syncHasRecoveryKey) {
                PrimaryButton(
                    when {
                        syncBusy -> "Syncing…"
                        state.syncFailed -> "Retry sync"
                        else -> "Sync now"
                    },
                    onSyncCloudData, Modifier.fillMaxWidth(), enabled = !syncBusy
                )
                Spacer(Modifier.height(5.dp))
                TextButton(onClick = onShowCloudRecoveryKey, enabled = !syncBusy) {
                    Text("Show saved recovery key", color = Palette.lilac)
                }
                TextButton(onClick = onForgetCloudRecoveryKey, enabled = !syncBusy) {
                    Text("Use a different recovery key", color = Palette.secondary)
                }
            } else {
                Text("Enter the recovery key created with this account. It is never uploaded.",
                    color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = syncRecoveryInput, onValueChange = { syncRecoveryInput = it.trim() },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Recovery key") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                )
                Spacer(Modifier.height(8.dp))
                PrimaryButton(
                    "Unlock and sync",
                    onClick = { onUnlockCloudSync(syncRecoveryInput); syncRecoveryInput = "" },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !syncBusy && syncRecoveryInput.isNotBlank()
                )
            }
            state.syncRecoveryKey?.let { key ->
                Spacer(Modifier.height(9.dp))
                Text("Save this 256-bit recovery key somewhere private. Anyone with it and your account can decrypt your synced library; Soundtrail cannot recover it.",
                    color = Palette.coral, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                // No SelectionContainer here on purpose. A long-press copy goes through the
                // system's own clipboard path, which this app cannot mark sensitive; the one
                // button below can, so it is the only way to copy the key.
                Text(key, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    color = Palette.primary, fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleMedium)
                PrimaryButton("Copy recovery key", { onCopyRecoveryKey(key) },
                    Modifier.fillMaxWidth())
                Text("Copied as a sensitive item, and cleared from the clipboard shortly " +
                    "afterwards where Android allows it.",
                    color = Palette.muted, style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = onDismissCloudRecoveryKey) {
                    Text("Hide recovery key", color = Palette.secondary)
                }
            }
            if (state.syncRollbackWarning) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "This server's history is older than this device's last sync. It may have " +
                        "been restored from a backup. Your library here is intact, but changes " +
                        "this device had already sent may be missing from the server.",
                    color = Palette.coral, style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
                PrimaryButton(
                    if (state.syncRepushBusy) "Re-pushing…" else "Re-push my library to this server",
                    onRepushSyncJournal, Modifier.fillMaxWidth(),
                    enabled = !state.syncRepushBusy && !syncBusy
                )
                Text(
                    "A restore is a legitimate thing for whoever runs the server to have done, " +
                        "so this is a warning and not a failure — and nothing is re-pushed " +
                        "without you asking. Re-pushing sends every stored record with the " +
                        "clocks and ciphertext it already has, so a record the server still " +
                        "has merges to the same winner and one it lost comes back.",
                    color = Palette.muted, style = MaterialTheme.typography.labelMedium
                )
            }

            if (state.syncConnected) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Signed-in devices", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Every device signed in to this account. The server stores no " +
                                "device name — only a token, an address and a time — so a row " +
                                "is either this device or the date it signed in.",
                            color = Palette.muted, style = MaterialTheme.typography.labelMedium
                        )
                    }
                    TextButton(onClick = onLoadSyncSessions, enabled = !state.syncSessionsLoading) {
                        Text(if (state.syncSessionsLoading) "Loading…" else "Refresh",
                            color = Palette.lilac)
                    }
                }
                state.syncSessionsError?.let { error ->
                    Text(error, color = Palette.coral, style = MaterialTheme.typography.labelMedium)
                }
                if (state.syncSessions.isEmpty() && !state.syncSessionsLoading &&
                    state.syncSessionsError == null
                ) {
                    Text("Not loaded yet. Tap Refresh to list the devices on this account.",
                        color = Palette.muted, style = MaterialTheme.typography.labelMedium)
                }
                state.syncSessions.forEach { session ->
                    val thisDevice = session.id == state.syncSessionId
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(session.label(thisDevice),
                                style = MaterialTheme.typography.bodyMedium)
                            if (session.expiresAt > 0L) {
                                Text("Expires ${formatSyncTime(session.expiresAt)}",
                                    color = Palette.muted,
                                    style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        // No sign-out beside this device's own row: that is what "Sign out on
                        // this device" below is for, and two ways to do the same destructive
                        // thing is one too many.
                        if (!session.current && !thisDevice) {
                            TextButton(
                                onClick = { onSignOutSyncSession(session.id) },
                                enabled = !syncBusy
                            ) { Text("Sign out", color = Palette.coral) }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("Change password", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Changing your password signs every other device out — including this one, " +
                        "which is then given the one session that survives. Your recovery key " +
                        "is NOT rotated: the password only signs you in, it has never decrypted " +
                        "anything, so nobody should read a password change as a new key.",
                    color = Palette.muted, style = MaterialTheme.typography.labelMedium
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = passwordCurrent, onValueChange = { passwordCurrent = it },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Current password") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password, imeAction = ImeAction.Next
                    )
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = passwordNext,
                    onValueChange = { passwordNext = it.take(SessionPolicy.PASSWORD_MAX_LENGTH) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("New password") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password, imeAction = ImeAction.Next
                    )
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = passwordConfirm,
                    onValueChange = { passwordConfirm = it.take(SessionPolicy.PASSWORD_MAX_LENGTH) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Confirm new password") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password, imeAction = ImeAction.Done
                    )
                )
                // The server's own rules, read from the same place the service reads them, so
                // what this form says and what a refusal would have said cannot disagree. An
                // untouched field is not complained about; that is this form's decision, not
                // the rule's.
                val passwordProblem = if (passwordNext.isEmpty()) {
                    null
                } else {
                    SessionPolicy.passwordProblem(passwordCurrent, passwordNext)
                        ?: if (passwordConfirm.isNotEmpty() && passwordConfirm != passwordNext) {
                            "The two new passwords do not match."
                        } else {
                            null
                        }
                }
                passwordProblem?.let { problem ->
                    Spacer(Modifier.height(6.dp))
                    Text(problem, color = Palette.coral, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.height(10.dp))
                PrimaryButton(
                    if (state.syncPasswordBusy) "Changing…" else "Change password",
                    onClick = { onChangeSyncPassword(passwordCurrent, passwordNext, passwordConfirm) },
                    modifier = Modifier.fillMaxWidth(),
                    // A null problem is the whole rule: in range, different from the current
                    // password, and confirmed. Restating the numbers here is how they drift.
                    enabled = !state.syncPasswordBusy && !syncBusy && passwordProblem == null &&
                        passwordCurrent.isNotEmpty() && passwordNext.isNotEmpty() &&
                        passwordNext == passwordConfirm
                )
            }

            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onDisconnectCloudSync, enabled = !syncBusy) {
                Text("Sign out on this device", color = Palette.coral)
            }
            TextButton(onClick = { confirmDeleteCloudAccount = true }, enabled = !syncBusy) {
                Text("Delete account and remote sync data…", color = Palette.coral)
            }
        }
    }
    if (confirmDeleteCloudAccount) {
        AlertDialog(
            onDismissRequest = { confirmDeleteCloudAccount = false },
            title = { Text("Delete sync account?") },
            text = { Text("This permanently deletes the account and encrypted sync history from your server. It does not delete this device's pins, playlists, automations, or audio files.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteCloudAccount = false
                    onDeleteCloudSyncAccount()
                }, enabled = !syncBusy) {
                    Text("Delete remote account", color = Palette.coral)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteCloudAccount = false }) { Text("Cancel") }
            },
            containerColor = Palette.elevated
        )
    }
}

@Composable
internal fun BackupSettingsCard(
    backupBusy: Boolean,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    managedBackups: ManagedBackupControls
) {
    var showManagedRestore by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteManaged by rememberSaveable { mutableStateOf(false) }
    if (showManagedRestore) {
        AlertDialog(
            onDismissRequest = { showManagedRestore = false },
            title = { Text("Restore an on-device backup?") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        "Restoring merges the snapshot into what is here now: missing items " +
                            "come back, and anything edited since is kept.",
                        color = Palette.secondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    managedBackups.status.backups.forEach { backup ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    formatSyncTime(backup.createdAt),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    "${backup.pins} pins · ${backup.playlists} playlists · " +
                                        "${backup.automations} automations · " +
                                        "${backup.sizeBytes / 1024} KiB",
                                    color = Palette.muted,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            TextButton(
                                onClick = {
                                    showManagedRestore = false
                                    managedBackups.onRestore(backup.fileName)
                                },
                                enabled = !managedBackups.status.busy
                            ) { Text("Restore") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showManagedRestore = false }) { Text("Close") }
            },
            containerColor = Palette.elevated
        )
    }
    if (confirmDeleteManaged) {
        AlertDialog(
            onDismissRequest = { confirmDeleteManaged = false },
            title = { Text("Delete on-device backups?") },
            text = {
                Text(
                    "Removes all ${managedBackups.status.backups.size} managed snapshot" +
                        "${if (managedBackups.status.backups.size == 1) "" else "s"}. " +
                        "Pins, playlists, and automations already here are not affected.",
                    color = Palette.secondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteManaged = false
                        managedBackups.onDeleteAll()
                    }
                ) { Text("Delete all", color = Palette.coral) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteManaged = false }) { Text("Cancel") }
            },
            containerColor = Palette.elevated
        )
    }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(43.dp).background(Palette.primary.copy(alpha = .15f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Backup, null, tint = Palette.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Backup & restore", style = MaterialTheme.typography.titleLarge)
                Text(if (backupBusy) "Working…" else "Everything local, in one file",
                    color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
            }
            if (backupBusy) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
        Spacer(Modifier.height(13.dp))
        Text("Write every pin, playlist, and automation to a JSON file you own — or read " +
            "one back on this or another device. The file goes only where you send it; " +
            "Soundtrail uploads nothing.",
            color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)

        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Managed on this device", style = MaterialTheme.typography.titleMedium)
                Text(
                    managedBackups.status.latest?.let { latest ->
                        "Last ${formatSyncTime(latest.createdAt)} · " +
                            "${managedBackups.status.backups.size} kept"
                    } ?: "No snapshot yet",
                    color = Palette.secondary, style = MaterialTheme.typography.bodyMedium
                )
            }
            if (managedBackups.status.busy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Switch(
                    checked = managedBackups.status.enabled,
                    onCheckedChange = managedBackups.onToggleEnabled
                )
            }
        }
        Text(
            "Soundtrail writes a snapshot automatically after a change and keeps the newest " +
                "${ManagedBackupStore.MAX_KEPT} in private app storage. Nothing is uploaded. " +
                "Android's own system backup may separately copy pins, playlists, and " +
                "automations to your Google account; tokens, mood text, and audio are never " +
                "included.",
            color = Palette.muted, style = MaterialTheme.typography.labelMedium
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TextButton(
                onClick = managedBackups.onBackupNow,
                enabled = !managedBackups.status.busy
            ) { Text("Back up now") }
            TextButton(
                onClick = { showManagedRestore = true },
                enabled = managedBackups.status.backups.isNotEmpty() &&
                    !managedBackups.status.busy
            ) { Text("Restore…") }
            TextButton(
                onClick = { confirmDeleteManaged = true },
                enabled = managedBackups.status.backups.isNotEmpty() &&
                    !managedBackups.status.busy
            ) { Text("Delete…", color = Palette.coral) }
        }

        Spacer(Modifier.height(6.dp))
        Text("A file you choose", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        PrimaryButton(if (backupBusy) "Working…" else "Export backup",
            onExportBackup, Modifier.fillMaxWidth(), enabled = !backupBusy)
        Spacer(Modifier.height(10.dp))
        PrimaryButton("Import backup",
            onImportBackup, Modifier.fillMaxWidth(), enabled = !backupBusy)
        Spacer(Modifier.height(9.dp))
        Text("A backup carries pins, playlists with their song links, and automations. " +
            "Account logins and imported audio files stay on this device — reconnect " +
            "accounts and re-attach audio after a restore. Importing keeps everything " +
            "already here and only adds what the file has.",
            color = Palette.muted, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun ListenBrainzSettingsCard(
    state: AppState,
    onSetListenBrainzEnabled: (Boolean) -> Unit,
    onSetListenBrainzNowPlaying: (Boolean) -> Unit,
    onSaveListenBrainzToken: (String) -> Unit,
    onClearListenBrainzPending: () -> Unit,
    onDisconnectListenBrainz: () -> Unit
) {
    var lbToken by remember { mutableStateOf("") }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(43.dp).background(Palette.lilac.copy(alpha = .17f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MusicNote, null, tint = Palette.lilac)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("ListenBrainz", style = MaterialTheme.typography.titleLarge)
                Text(
                    when {
                        state.listenBrainzConfigured -> "Connected" + if (state.listenBrainzUser.isNotBlank()) " as ${state.listenBrainzUser}" else ""
                        state.listenBrainzEnabled -> "Enabled · token needed"
                        else -> "Off · opt-in scrobbling"
                    },
                    color = if (state.listenBrainzConfigured) Palette.primary else Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Switch(checked = state.listenBrainzEnabled, onCheckedChange = onSetListenBrainzEnabled)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Scrobble what you play to ListenBrainz after half the track or four minutes. " +
                "Off by default. Your token stays on this device and is never logged.",
            color = Palette.secondary, style = MaterialTheme.typography.bodyMedium
        )
        if (state.listenBrainzEnabled) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Announce playing now", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Send a playing_now status when a song starts.",
                        color = Palette.muted,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Switch(
                    checked = state.listenBrainzNowPlaying,
                    onCheckedChange = onSetListenBrainzNowPlaying
                )
            }
        }
        if (state.listenBrainzConfigured) {
            Spacer(Modifier.height(8.dp))
            Text("Token: ${state.listenBrainzTokenMasked}", color = Palette.muted, style = MaterialTheme.typography.labelMedium)
            if (state.listenBrainzPending > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${state.listenBrainzPending} listen${if (state.listenBrainzPending == 1) "" else "s"} pending submission",
                        color = Palette.muted,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onClearListenBrainzPending) {
                        Text("Clear queue", color = Palette.coral)
                    }
                }
            }
            if (state.listenBrainzStatus.isNotBlank()) {
                Text(state.listenBrainzStatus, color = Palette.muted, style = MaterialTheme.typography.labelMedium)
            }
            if (state.listenBrainzError.isNotBlank()) {
                Text(state.listenBrainzError, color = Palette.coral, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onDisconnectListenBrainz) { Text("Disconnect ListenBrainz", color = Palette.coral) }
        } else if (state.listenBrainzEnabled) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = lbToken, onValueChange = { lbToken = it.trim() },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("ListenBrainz user token") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
            )
            Spacer(Modifier.height(8.dp))
            PrimaryButton("Save token", { onSaveListenBrainzToken(lbToken); lbToken = "" }, Modifier.fillMaxWidth(), enabled = lbToken.isNotBlank())
            Spacer(Modifier.height(4.dp))
            Text("Get your token from listenbrainz.org/settings.", color = Palette.muted, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
internal fun PrivacySummaryCard() {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, null, tint = Palette.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(9.dp))
            Text("Private by design", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(7.dp))
        Text("Location is requested only when you choose it. Saved pin locations enter sync " +
            "only as end-to-end encrypted records when you enable sync. Pins are rendered " +
            "on-device; map requests use public tile coordinates. Music streams directly from " +
            "public YouTube Music endpoints without an account, from the Jellyfin server you " +
            "connected, or from local audio files. No background location tracking.",
            color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun formatSyncTime(timestamp: Long): String =
    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(timestamp))
