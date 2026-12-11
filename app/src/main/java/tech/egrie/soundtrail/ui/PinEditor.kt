package tech.egrie.soundtrail.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import tech.egrie.soundtrail.PinInput
import tech.egrie.soundtrail.data.GeoPoint
import tech.egrie.soundtrail.integrations.MusicLinkParser
import tech.egrie.soundtrail.integrations.TrackResult
import java.util.Locale

@Composable
internal fun PinEditor(
    draft: PinDraft,
    currentLocation: GeoPoint?,
    locating: Boolean,
    onBack: () -> Unit,
    onLocate: () -> Unit,
    onSearchYouTubeMusic: suspend (String) -> List<TrackResult>,
    onSave: (PinInput) -> Boolean
) {
    var title by rememberSaveable(draft.nonce) { mutableStateOf(draft.title) }
    var artist by rememberSaveable(draft.nonce) { mutableStateOf(draft.artist) }
    var url by rememberSaveable(draft.nonce) { mutableStateOf(draft.url) }
    var place by rememberSaveable(draft.nonce) { mutableStateOf("") }
    var note by rememberSaveable(draft.nonce) { mutableStateOf("") }
    // A long-press on the map hands the editor its exact coordinates.
    var manual by rememberSaveable(draft.nonce) { mutableStateOf(draft.lat != null && draft.lon != null) }
    var latitude by rememberSaveable(draft.nonce) { mutableStateOf(draft.lat?.toString() ?: "") }
    var longitude by rememberSaveable(draft.nonce) { mutableStateOf(draft.lon?.toString() ?: "") }

    // If a draft carries title/artist without a link (for example from a TheAudioDB lookup),
    // seed the YouTube Music search box so the listener can attach the playable track in one tap.
    val seededQuery = remember(draft.nonce) {
        if (draft.url.isBlank() && draft.title.isNotBlank()) {
            listOf(draft.title, draft.artist).filter { it.isNotBlank() }.joinToString(" ")
        } else {
            ""
        }
    }
    var searchQuery by rememberSaveable(draft.nonce) { mutableStateOf(seededQuery) }
    var showManualLink by rememberSaveable(draft.nonce) {
        mutableStateOf(draft.url.isNotBlank() && MusicLinkParser.fromText(draft.url) == null)
    }

    var dropdownOpen by remember(draft.nonce) {
        mutableStateOf(searchQuery.isNotBlank() && MusicLinkParser.fromText(url) == null)
    }
    var rawResults by remember(draft.nonce) { mutableStateOf<List<TrackResult>>(emptyList()) }
    var fetchedQuery by remember(draft.nonce) { mutableStateOf("") }
    var searching by remember(draft.nonce) { mutableStateOf(false) }
    var searchError by remember(draft.nonce) { mutableStateOf<String?>(null) }
    var searchNonce by remember(draft.nonce) { mutableStateOf(0) }
    var immediateNonce by remember(draft.nonce) { mutableStateOf(-1) }
    val queryCache = remember(draft.nonce) { LinkedHashMap<String, List<TrackResult>>() }

    fun triggerImmediateSearch() {
        val next = searchNonce + 1
        immediateNonce = next
        searchNonce = next
    }

    LaunchedEffect(searchQuery, dropdownOpen, searchNonce) {
        val normalized = PinSongPicker.normalizeQuery(searchQuery)
        val key = PinSongPicker.cacheKey(normalized)
        val immediate = searchNonce == immediateNonce && searchNonce > 0

        if (!dropdownOpen || normalized.isEmpty()) {
            searching = false
            searchError = null
            if (normalized.isEmpty()) {
                rawResults = emptyList()
                fetchedQuery = ""
            }
            return@LaunchedEffect
        }

        val cached = queryCache[key]
        if (cached != null && !immediate) {
            rawResults = cached
            fetchedQuery = normalized
            searching = false
            searchError = null
            return@LaunchedEffect
        }

        if (!immediate && !PinSongPicker.shouldAutoSearch(normalized)) {
            searching = false
            searchError = null
            return@LaunchedEffect
        }

        if (!immediate) {
            delay(PinSongPicker.DEBOUNCE_MS)
        }

        searching = true
        searchError = null
        try {
            val found = onSearchYouTubeMusic(normalized)
            if (queryCache.size >= PinSongPicker.MAX_CACHED_QUERIES) {
                val oldestKey = queryCache.keys.firstOrNull()
                if (oldestKey != null) queryCache.remove(oldestKey)
            }
            queryCache[key] = found
            rawResults = found
            fetchedQuery = normalized
            searching = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            searching = false
            searchError = e.message?.takeIf { it.isNotBlank() }
                ?: "YouTube Music search is unavailable."
        }
    }

    val provider = MusicLinkParser.fromText(url)?.provider
    val normalizedQuery = PinSongPicker.normalizeQuery(searchQuery)
    val (candidatePool, poolQuery) = remember(normalizedQuery, rawResults, fetchedQuery) {
        PinSongPicker.bestCachedCandidates(
            query = normalizedQuery,
            cache = queryCache,
            fallbackCandidates = rawResults,
            fallbackQuery = fetchedQuery
        )
    }
    val narrowedResults = remember(candidatePool, normalizedQuery, poolQuery) {
        PinSongPicker.narrow(
            candidates = candidatePool,
            query = normalizedQuery,
            fetchedForQuery = poolQuery
        )
    }
    val isExactFetch = normalizedQuery.isNotEmpty() &&
        PinSongPicker.cacheKey(normalizedQuery) == PinSongPicker.cacheKey(fetchedQuery)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        IconButton(onClick = onBack) {
            Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = Palette.text)
        }
        Spacer(Modifier.height(12.dp))
        Text("New soundspot", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(4.dp))
        Text("Add a song and a place you want to remember.",
            color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))

        SurfaceCard(Modifier.fillMaxWidth()) {
            Text("Song", style = MaterialTheme.typography.titleMedium, color = Palette.primary)
            Spacer(Modifier.height(3.dp))
            Text(
                "Search YouTube Music and pick a track — no link needed.",
                color = Palette.secondary,
                style = MaterialTheme.typography.labelMedium
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { text ->
                    val cleaned = text.take(120)
                    searchQuery = cleaned
                    searchError = null
                    val pastedLink = MusicLinkParser.fromText(cleaned)
                    if (pastedLink != null) {
                        url = pastedLink.url
                        dropdownOpen = false
                    } else {
                        dropdownOpen = cleaned.isNotBlank()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Search YouTube Music") },
                placeholder = { Text("Type a song title or artist…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    when {
                        searching -> CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Palette.primary
                        )
                        searchQuery.isNotEmpty() -> IconButton(onClick = {
                            searchQuery = ""
                            dropdownOpen = false
                            searchError = null
                            rawResults = emptyList()
                            fetchedQuery = ""
                        }) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = Palette.muted
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    if (searchQuery.isNotBlank()) {
                        dropdownOpen = true
                        triggerImmediateSearch()
                    }
                })
            )

            // Anchored inline dropdown so picking a song never steals keyboard focus or gets
            // clipped behind the soft keyboard inside the scrollable editor.
            if (dropdownOpen && normalizedQuery.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                val dropdownShape = RoundedCornerShape(12.dp)
                Column(
                    Modifier.fillMaxWidth()
                        .clip(dropdownShape)
                        .background(Palette.elevated)
                        .border(1.dp, Palette.border, dropdownShape)
                ) {
                    when {
                        narrowedResults.isNotEmpty() -> {
                            narrowedResults.forEachIndexed { index, track ->
                                if (index > 0) {
                                    HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))
                                }
                                SongDropdownRow(
                                    track = track,
                                    onSelect = {
                                        title = track.title
                                        artist = track.artist
                                        url = track.url
                                        searchQuery = ""
                                        dropdownOpen = false
                                        searchError = null
                                        showManualLink = false
                                    }
                                )
                            }
                            if (searching) {
                                HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))
                                Row(
                                    Modifier.fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = Palette.primary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "Refining matches on YouTube Music…",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Palette.muted
                                    )
                                }
                            }
                        }
                        searchError != null -> {
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    searchError ?: "YouTube Music search is unavailable.",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Palette.coral
                                )
                                TextButton(onClick = { triggerImmediateSearch() }) {
                                    Text("Retry", color = Palette.primary)
                                }
                            }
                        }
                        !PinSongPicker.shouldAutoSearch(normalizedQuery) && !searching -> {
                            Text(
                                "Type at least ${PinSongPicker.MIN_QUERY_LENGTH} characters to search YouTube Music.",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = Palette.muted
                            )
                        }
                        isExactFetch && !searching -> {
                            Text(
                                "No YouTube Music songs matched \"$normalizedQuery\".",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = Palette.muted
                            )
                        }
                        else -> {
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Palette.primary
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "Searching YouTube Music…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Palette.secondary
                                )
                            }
                        }
                    }
                }
            }

            if (provider != null) {
                Spacer(Modifier.height(12.dp))
                val selectedShape = RoundedCornerShape(12.dp)
                Row(
                    Modifier.fillMaxWidth()
                        .clip(selectedShape)
                        .background(Palette.elevated)
                        .border(1.dp, Palette.primary.copy(alpha = 0.45f), selectedShape)
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProviderArtwork(provider, Modifier.size(40.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            title.ifBlank { "Selected track" },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            artist.ifBlank { provider.label },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium,
                            color = Palette.secondary
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    ProviderPill(provider)
                    IconButton(
                        onClick = {
                            url = ""
                            title = ""
                            artist = ""
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Clear selected song",
                            tint = Palette.muted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (provider != null || showManualLink) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    title, { title = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Song title *") }
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    artist, { artist = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Artist (optional)") }
                )
            }

            if (showManualLink) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    url, { url = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("YouTube Music or Jellyfin link") },
                    placeholder = { Text("ytmusic:track:… or jellyfin:item:…") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                if (provider == null && url.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Search YouTube Music above to pick a track without a link, or paste a " +
                            "ytmusic:track: or jellyfin:item: reference from the Search tab.",
                        style = MaterialTheme.typography.labelMedium,
                        color = Palette.coral
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { showManualLink = !showManualLink }) {
                Icon(
                    Icons.Rounded.Link,
                    contentDescription = null,
                    tint = Palette.lilac,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (showManualLink) "Hide link field" else "Or paste a Jellyfin / track link",
                    color = Palette.lilac
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        SurfaceCard(Modifier.fillMaxWidth()) {
            Text("Place", style = MaterialTheme.typography.titleMedium, color = Palette.primary)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                place, { place = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Place name") }, placeholder = { Text("The little café on the corner") }
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.LocationOn, null, tint = Palette.primary)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (manual) "Custom coordinates" else if (currentLocation == null) "No location selected" else "Current location",
                        style = MaterialTheme.typography.titleMedium)
                    if (!manual && currentLocation != null) {
                        Text(String.format(Locale.getDefault(), "%.5f, %.5f",
                            currentLocation.latitude, currentLocation.longitude),
                            color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (locating) CircularProgressIndicator(modifier = Modifier.width(20.dp), strokeWidth = 2.dp)
            }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = { manual = false; onLocate() }) {
                Text(if (currentLocation == null) "Use my location" else "Refresh location",
                    color = Palette.primary)
            }
            TextButton(onClick = { manual = !manual }) {
                Text(if (manual) "Use device location instead" else "Enter coordinates instead",
                    color = Palette.lilac)
            }
            if (manual) {
                Text("Latitude −90 to 90 · Longitude −180 to 180. Use a decimal point.",
                    color = Palette.secondary, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(7.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        latitude, { latitude = it }, modifier = Modifier.weight(1f), singleLine = true,
                        label = { Text("Latitude") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                    )
                    OutlinedTextField(
                        longitude, { longitude = it }, modifier = Modifier.weight(1f), singleLine = true,
                        label = { Text("Longitude") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                note, { note = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text("A note about this place (optional)") }, minLines = 2, maxLines = 4
            )
        }
        Spacer(Modifier.height(18.dp))
        PrimaryButton("Save this soundspot", {
            val point = if (manual) {
                val lat = latitude.trim().toDoubleOrNull()
                val lon = longitude.trim().toDoubleOrNull()
                if (lat != null && lon != null) GeoPoint(lat, lon) else null
            } else currentLocation
            onSave(PinInput(title, artist, place, note, url, point))
        }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        Text("Pins are saved on this device. All music plays directly in Soundtrail.",
            color = Palette.muted, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun SongDropdownRow(track: TrackResult, onSelect: () -> Unit) {
    val duration = PinSongPicker.formatDuration(track.durationMs)
    val subtitle = listOfNotNull(
        track.artist.takeIf { it.isNotBlank() },
        duration
    ).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ProviderArtwork(track.provider, Modifier.size(38.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Palette.text
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.secondary
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            Icons.Rounded.Add,
            contentDescription = "Select ${track.title}",
            tint = Palette.primary,
            modifier = Modifier.size(18.dp)
        )
    }
}
