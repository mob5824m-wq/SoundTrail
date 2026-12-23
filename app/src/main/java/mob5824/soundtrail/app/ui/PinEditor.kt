package mob5824.soundtrail.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mob5824.soundtrail.app.PinInput
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.data.PinIcon
import mob5824.soundtrail.app.integrations.AddressGeocoder
import mob5824.soundtrail.app.integrations.AddressMatch
import mob5824.soundtrail.app.integrations.MusicLinkParser
import mob5824.soundtrail.app.integrations.TrackResult
import mob5824.soundtrail.app.integrations.YouTubeMusicCollection
import mob5824.soundtrail.app.assistant.LocationMoodMapper
import java.util.Locale

private enum class PinSearchKind(val label: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    PLAYLISTS("Playlists")
}

@Composable
internal fun PinEditor(
    draft: PinDraft,
    currentLocation: GeoPoint?,
    locating: Boolean,
    onBack: () -> Unit,
    onLocate: () -> Unit,
    onSearchYouTubeMusic: suspend (String) -> List<TrackResult>,
    onSearchYouTubeAlbums: suspend (String) -> List<YouTubeMusicCollection> = { emptyList() },
    onSearchYouTubePlaylists: suspend (String) -> List<YouTubeMusicCollection> = { emptyList() },
    onLoadYouTubeAlbumTracks: suspend (YouTubeMusicCollection) -> List<TrackResult> = { emptyList() },
    onLoadYouTubePlaylistTracks: suspend (YouTubeMusicCollection) -> List<TrackResult> = { emptyList() },
    onSearchAddresses: suspend (String, Boolean) -> List<AddressMatch>,
    onSave: (PinInput) -> Boolean
) {
    var title by rememberSaveable(draft.nonce) { mutableStateOf(draft.title) }
    var artist by rememberSaveable(draft.nonce) { mutableStateOf(draft.artist) }
    var url by rememberSaveable(draft.nonce) { mutableStateOf(draft.url) }
    var place by rememberSaveable(draft.nonce) { mutableStateOf(draft.place) }
    var note by rememberSaveable(draft.nonce) { mutableStateOf(draft.note) }
    var autoPlayOnArrival by rememberSaveable(draft.nonce) { mutableStateOf(draft.autoPlayOnArrival) }
    var iconKey by rememberSaveable(draft.nonce) { mutableStateOf(draft.iconKey) }
    val selectedIcon = PinIcon.fromKey(iconKey)
    val isEditing = draft.editPinId != null
    // A long-press on the map hands the editor its exact coordinates, so keep the address/coordinate
    // picker collapsed by default unless the listener explicitly asks to change the spot.
    var manual by rememberSaveable(draft.nonce) { mutableStateOf(draft.lat != null && draft.lon != null) }
    var showLocationPicker by rememberSaveable(draft.nonce) { mutableStateOf(!draft.fromMap) }
    var showCoordinates by rememberSaveable(draft.nonce) { mutableStateOf(!draft.fromMap && draft.lat != null && draft.lon != null) }
    var latitude by rememberSaveable(draft.nonce) { mutableStateOf(draft.lat?.toString() ?: "") }
    var longitude by rememberSaveable(draft.nonce) { mutableStateOf(draft.lon?.toString() ?: "") }
    var addressQuery by rememberSaveable(draft.nonce) { mutableStateOf("") }
    var selectedAddressSummary by rememberSaveable(draft.nonce) { mutableStateOf("") }
    var addressDropdownOpen by remember(draft.nonce) { mutableStateOf(false) }
    var addressResults by remember(draft.nonce) { mutableStateOf<List<AddressMatch>>(emptyList()) }
    var addressFetchedQuery by remember(draft.nonce) { mutableStateOf("") }
    var addressSearching by remember(draft.nonce) { mutableStateOf(false) }
    var addressError by remember(draft.nonce) { mutableStateOf<String?>(null) }
    var addressSearchNonce by remember(draft.nonce) { mutableStateOf(0) }
    var addressImmediateNonce by remember(draft.nonce) { mutableStateOf(-1) }
    val addressCache = remember(draft.nonce) { LinkedHashMap<String, List<AddressMatch>>() }

    fun triggerImmediateAddressSearch() {
        val next = addressSearchNonce + 1
        addressImmediateNonce = next
        addressSearchNonce = next
    }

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
    var searchKind by rememberSaveable(draft.nonce) { mutableStateOf(PinSearchKind.SONGS) }
    var rawResults by remember(draft.nonce) { mutableStateOf<List<TrackResult>>(emptyList()) }
    var collectionResults by remember(draft.nonce) { mutableStateOf<List<YouTubeMusicCollection>>(emptyList()) }
    var loadingCollection by remember(draft.nonce) { mutableStateOf(false) }
    var attachedCollectionName by rememberSaveable(draft.nonce) { mutableStateOf<String?>(null) }
    var attachedCollectionKind by rememberSaveable(draft.nonce) { mutableStateOf<String?>(null) }
    var attachedCollectionTracks by remember(draft.nonce) { mutableStateOf<List<TrackResult>>(emptyList()) }
    var fetchedQuery by remember(draft.nonce) { mutableStateOf("") }
    var searching by remember(draft.nonce) { mutableStateOf(false) }
    var searchError by remember(draft.nonce) { mutableStateOf<String?>(null) }
    var searchNonce by remember(draft.nonce) { mutableStateOf(0) }
    var immediateNonce by remember(draft.nonce) { mutableStateOf(-1) }
    val queryCache = remember(draft.nonce) { LinkedHashMap<String, List<TrackResult>>() }
    val collectionCache = remember(draft.nonce) { LinkedHashMap<String, List<YouTubeMusicCollection>>() }
    val coroutineScope = rememberCoroutineScope()

    fun triggerImmediateSearch() {
        val next = searchNonce + 1
        immediateNonce = next
        searchNonce = next
    }

    LaunchedEffect(searchQuery, searchKind, dropdownOpen, searchNonce) {
        val normalized = PinSongPicker.normalizeQuery(searchQuery)
        val key = "${searchKind.name}:${PinSongPicker.cacheKey(normalized)}"
        val immediate = searchNonce == immediateNonce && searchNonce > 0

        if (!dropdownOpen || normalized.isEmpty()) {
            searching = false
            searchError = null
            if (normalized.isEmpty()) {
                rawResults = emptyList()
                collectionResults = emptyList()
                fetchedQuery = ""
            }
            return@LaunchedEffect
        }

        if (searchKind == PinSearchKind.SONGS) {
            val cached = queryCache[PinSongPicker.cacheKey(normalized)]
            if (cached != null && !immediate) {
                rawResults = cached
                fetchedQuery = normalized
                searching = false
                searchError = null
                return@LaunchedEffect
            }
        } else {
            val cached = collectionCache[key]
            if (cached != null && !immediate) {
                collectionResults = cached
                fetchedQuery = normalized
                searching = false
                searchError = null
                return@LaunchedEffect
            }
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
            when (searchKind) {
                PinSearchKind.SONGS -> {
                    val found = onSearchYouTubeMusic(normalized)
                    if (queryCache.size >= PinSongPicker.MAX_CACHED_QUERIES) {
                        val oldestKey = queryCache.keys.firstOrNull()
                        if (oldestKey != null) queryCache.remove(oldestKey)
                    }
                    queryCache[PinSongPicker.cacheKey(normalized)] = found
                    rawResults = found
                }
                PinSearchKind.ALBUMS -> {
                    val found = onSearchYouTubeAlbums(normalized)
                    if (collectionCache.size >= PinSongPicker.MAX_CACHED_QUERIES) {
                        val oldestKey = collectionCache.keys.firstOrNull()
                        if (oldestKey != null) collectionCache.remove(oldestKey)
                    }
                    collectionCache[key] = found
                    collectionResults = found
                }
                PinSearchKind.PLAYLISTS -> {
                    val found = onSearchYouTubePlaylists(normalized)
                    if (collectionCache.size >= PinSongPicker.MAX_CACHED_QUERIES) {
                        val oldestKey = collectionCache.keys.firstOrNull()
                        if (oldestKey != null) collectionCache.remove(oldestKey)
                    }
                    collectionCache[key] = found
                    collectionResults = found
                }
            }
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

    LaunchedEffect(addressQuery, addressDropdownOpen, addressSearchNonce) {
        val normalized = AddressGeocoder.normalizeQuery(addressQuery)
        val key = AddressGeocoder.cacheKey(normalized)
        val immediate = addressSearchNonce == addressImmediateNonce && addressSearchNonce > 0

        if (!addressDropdownOpen || normalized.isEmpty()) {
            addressSearching = false
            addressError = null
            if (normalized.isEmpty()) {
                addressResults = emptyList()
                addressFetchedQuery = ""
            }
            return@LaunchedEffect
        }

        val cached = addressCache[key]
        if (cached != null && !immediate) {
            addressResults = cached
            addressFetchedQuery = normalized
            addressSearching = false
            addressError = null
            return@LaunchedEffect
        }

        if (!immediate && !AddressGeocoder.shouldAutoSearch(normalized)) {
            addressSearching = false
            addressError = null
            return@LaunchedEffect
        }

        if (!immediate) {
            delay(AddressGeocoder.DEBOUNCE_MS)
        }

        addressSearching = true
        addressError = null
        try {
            val found = onSearchAddresses(normalized, immediate)
            if (addressCache.size >= AddressGeocoder.MAX_CACHED_QUERIES) {
                val oldestKey = addressCache.keys.firstOrNull()
                if (oldestKey != null) addressCache.remove(oldestKey)
            }
            addressCache[key] = found
            addressResults = found
            addressFetchedQuery = normalized
            addressSearching = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            addressSearching = false
            addressError = e.message?.takeIf { it.isNotBlank() }
                ?: "Address search is unavailable."
        }
    }

    val normalizedAddressQuery = AddressGeocoder.normalizeQuery(addressQuery)
    val isExactAddressFetch = normalizedAddressQuery.isNotEmpty() &&
        AddressGeocoder.cacheKey(normalizedAddressQuery) == AddressGeocoder.cacheKey(addressFetchedQuery)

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
        Text(
            if (isEditing) "Edit soundspot" else "New soundspot",
            style = MaterialTheme.typography.headlineLarge
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (isEditing) {
                "Update the song, place name, coordinates, or memory note."
            } else {
                "Add a song and a place you want to remember."
            },
            color = Palette.secondary, style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(16.dp))

        SurfaceCard(Modifier.fillMaxWidth()) {
            Text("Music", style = MaterialTheme.typography.titleMedium, color = Palette.primary)
            Spacer(Modifier.height(3.dp))
            Text(
                "Search YouTube Music for a song, album, or playlist.",
                color = Palette.secondary,
                style = MaterialTheme.typography.labelMedium
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PinSearchKind.entries.forEach { kind ->
                    val selected = kind == searchKind
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) Palette.primary.copy(alpha = 0.16f)
                                else Palette.elevated
                            )
                            .border(
                                1.dp,
                                if (selected) Palette.primary else Palette.border,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                if (searchKind != kind) {
                                    searchKind = kind
                                    searchError = null
                                    rawResults = emptyList()
                                    collectionResults = emptyList()
                                    fetchedQuery = ""
                                    if (searchQuery.isNotBlank()) dropdownOpen = true
                                }
                            }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            kind.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) Palette.primary else Palette.text
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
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
                label = { Text("Search YouTube Music ${searchKind.label.lowercase(Locale.US)}") },
                placeholder = {
                    Text(
                        when (searchKind) {
                            PinSearchKind.SONGS -> "Type a song title or artist…"
                            PinSearchKind.ALBUMS -> "Type an album name or artist…"
                            PinSearchKind.PLAYLISTS -> "Type a playlist name or paste a link…"
                        }
                    )
                },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    when {
                        searching || loadingCollection -> CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Palette.primary
                        )
                        searchQuery.isNotEmpty() -> IconButton(onClick = {
                            searchQuery = ""
                            dropdownOpen = false
                            searchError = null
                            rawResults = emptyList()
                            collectionResults = emptyList()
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

            // Anchored inline dropdown so picking music never steals keyboard focus or gets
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
                        loadingCollection -> {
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
                                    "Loading tracks…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Palette.secondary
                                )
                            }
                        }
                        searchKind == PinSearchKind.SONGS && narrowedResults.isNotEmpty() -> {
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
                                        attachedCollectionName = null
                                        attachedCollectionKind = null
                                        attachedCollectionTracks = emptyList()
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
                        searchKind != PinSearchKind.SONGS && collectionResults.isNotEmpty() -> {
                            collectionResults.take(8).forEachIndexed { index, collection ->
                                if (index > 0) {
                                    HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))
                                }
                                CollectionDropdownRow(
                                    collection = collection,
                                    isAlbum = searchKind == PinSearchKind.ALBUMS,
                                    onSelect = {
                                        val pickedKind = searchKind
                                        loadingCollection = true
                                        searchError = null
                                        coroutineScope.launch {
                                            try {
                                                val tracks = if (pickedKind == PinSearchKind.ALBUMS) {
                                                    onLoadYouTubeAlbumTracks(collection)
                                                } else {
                                                    onLoadYouTubePlaylistTracks(collection)
                                                }
                                                val first = tracks.firstOrNull()
                                                if (first == null) {
                                                    searchError = "No playable tracks found in “${collection.title}”."
                                                } else {
                                                    title = collection.title
                                                    artist = collection.author.ifBlank { first.artist }
                                                    url = first.url
                                                    attachedCollectionName = collection.title
                                                    attachedCollectionKind = if (pickedKind == PinSearchKind.ALBUMS) "Album" else "Playlist"
                                                    attachedCollectionTracks = tracks
                                                    searchQuery = ""
                                                    dropdownOpen = false
                                                    showManualLink = false
                                                }
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                searchError = e.message?.takeIf { it.isNotBlank() }
                                                    ?: "Couldn't load tracks for “${collection.title}”."
                                            } finally {
                                                loadingCollection = false
                                            }
                                        }
                                    }
                                )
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
                                "No YouTube Music ${searchKind.label.lowercase(Locale.US)} matched \"$normalizedQuery\".",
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

            if (attachedCollectionName != null && attachedCollectionTracks.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                val pillShape = RoundedCornerShape(12.dp)
                Row(
                    Modifier.fillMaxWidth()
                        .clip(pillShape)
                        .background(Palette.primary.copy(alpha = 0.12f))
                        .border(1.dp, Palette.primary.copy(alpha = 0.45f), pillShape)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (attachedCollectionKind == "Album") Icons.Rounded.Album else Icons.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = Palette.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${attachedCollectionKind ?: "Collection"}: $attachedCollectionName",
                            style = MaterialTheme.typography.labelLarge,
                            color = Palette.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${attachedCollectionTracks.size} songs · saves as a playlist for this place",
                            style = MaterialTheme.typography.labelSmall,
                            color = Palette.secondary
                        )
                    }
                    IconButton(
                        onClick = {
                            attachedCollectionName = null
                            attachedCollectionKind = null
                            attachedCollectionTracks = emptyList()
                            url = ""
                            title = ""
                            artist = ""
                        },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Remove attached collection",
                            tint = Palette.muted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (provider != null && attachedCollectionName == null) {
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
                    ProviderArtwork(
                        provider = provider,
                        modifier = Modifier.size(40.dp),
                        url = url,
                        shape = RoundedCornerShape(11.dp)
                    )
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
                    label = {
                        Text(
                            when (attachedCollectionKind) {
                                "Album" -> "Album title *"
                                "Playlist" -> "Playlist title *"
                                else -> "Song title *"
                            }
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    artist,
                    { artist = mob5824.soundtrail.app.taste.TasteQuiz.capitalizeWords(it) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Artist (optional)") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    if (draft.fromMap && !showLocationPicker) "Spot picked on map" else "Place",
                    style = MaterialTheme.typography.titleMedium,
                    color = Palette.primary
                )
                if (draft.fromMap) {
                    TextButton(onClick = { showLocationPicker = !showLocationPicker }) {
                        Text(
                            if (showLocationPicker) "Hide location picker" else "Change spot",
                            color = Palette.lilac
                        )
                    }
                }
            }
            if (showLocationPicker) {
                Spacer(Modifier.height(3.dp))
                Text(
                    "Search an address, use your current location, or enter coordinates.",
                    color = Palette.secondary,
                    style = MaterialTheme.typography.labelMedium
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = addressQuery,
                    onValueChange = { text ->
                        val cleaned = text.take(140)
                        addressQuery = cleaned
                        addressError = null
                        addressDropdownOpen = cleaned.isNotBlank()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Search address or place") },
                    placeholder = { Text("123 Main St, café, or city…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        when {
                            addressSearching -> CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Palette.primary
                            )
                            addressQuery.isNotEmpty() -> IconButton(onClick = {
                                addressQuery = ""
                                addressDropdownOpen = false
                                addressError = null
                                addressResults = emptyList()
                                addressFetchedQuery = ""
                            }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Clear address search",
                                    tint = Palette.muted
                                )
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (addressQuery.isNotBlank()) {
                            addressDropdownOpen = true
                            triggerImmediateAddressSearch()
                        }
                    })
                )

                if (addressDropdownOpen && normalizedAddressQuery.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    val dropdownShape = RoundedCornerShape(12.dp)
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(dropdownShape)
                            .background(Palette.elevated)
                            .border(1.dp, Palette.border, dropdownShape)
                    ) {
                        when {
                            addressResults.isNotEmpty() -> {
                                addressResults.forEachIndexed { index, match ->
                                    if (index > 0) {
                                        HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))
                                    }
                                    AddressDropdownRow(
                                        match = match,
                                        onSelect = {
                                            latitude = String.format(Locale.US, "%.6f", match.point.latitude)
                                            longitude = String.format(Locale.US, "%.6f", match.point.longitude)
                                            manual = true
                                            selectedAddressSummary = match.summary
                                            if (place.isBlank()) place = match.label
                                            addressQuery = ""
                                            addressDropdownOpen = false
                                            addressError = null
                                        }
                                    )
                                }
                                if (addressSearching) {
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
                                            "Updating address matches…",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Palette.muted
                                        )
                                    }
                                }
                            }
                            addressError != null -> {
                                Row(
                                    Modifier.fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        addressError ?: "Address search is unavailable.",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Palette.coral
                                    )
                                    TextButton(onClick = { triggerImmediateAddressSearch() }) {
                                        Text("Retry", color = Palette.primary)
                                    }
                                }
                            }
                            !AddressGeocoder.shouldAutoSearch(normalizedAddressQuery) && !addressSearching -> {
                                Text(
                                    "Type at least ${AddressGeocoder.MIN_QUERY_LENGTH} characters to search addresses.",
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Palette.muted
                                )
                            }
                            isExactAddressFetch && !addressSearching -> {
                                Text(
                                    "No addresses matched \"$normalizedAddressQuery\". Try adding a city or street name.",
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
                                        "Searching OpenStreetMap addresses…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Palette.secondary
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Text(
                    "Your map location is already set — just give this spot a name if you'd like.",
                    color = Palette.secondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }

            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                place, { place = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Place name") }, placeholder = { Text("The little café on the corner") }
            )
            val placeMood = remember(place) { LocationMoodMapper.forDestination(place) }
            if (placeMood != null) {
                Spacer(Modifier.height(8.dp))
                val suggestionShape = RoundedCornerShape(12.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(suggestionShape)
                        .background(Palette.lilac.copy(alpha = 0.14f))
                        .border(1.dp, Palette.lilac.copy(alpha = 0.55f), suggestionShape)
                        .clickable {
                            searchQuery = placeMood.playlistQuery
                            dropdownOpen = true
                            triggerImmediateSearch()
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Search, null, tint = Palette.lilac, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Suggest ${placeMood.moodLabel} for “${place.trim()}”",
                        color = Palette.lilac,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Map icon", style = MaterialTheme.typography.labelMedium, color = Palette.secondary)
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PinIcon.entries.forEach { option ->
                    val active = option == selectedIcon
                    val chipShape = RoundedCornerShape(50)
                    Text(
                        option.label,
                        color = if (active) Palette.primary else Palette.secondary,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .clip(chipShape)
                            .background(if (active) Palette.primary.copy(alpha = 0.18f) else Palette.elevated)
                            .border(
                                1.dp,
                                if (active) Palette.primary.copy(alpha = 0.7f) else Palette.border,
                                chipShape
                            )
                            .clickable { iconKey = option.key }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    )
                }
            }
            if (showLocationPicker) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LocationOn, null, tint = Palette.primary)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        val latNum = latitude.trim().toDoubleOrNull()
                        val lonNum = longitude.trim().toDoubleOrNull()
                        val statusTitle = when {
                            manual && selectedAddressSummary.isNotBlank() -> "Selected address"
                            manual -> "Custom coordinates"
                            currentLocation != null -> "Current location"
                            else -> "No location selected"
                        }
                        val statusDetail = when {
                            manual && selectedAddressSummary.isNotBlank() -> selectedAddressSummary
                            manual && latNum != null && lonNum != null ->
                                String.format(Locale.getDefault(), "%.5f, %.5f", latNum, lonNum)
                            !manual && currentLocation != null ->
                                String.format(Locale.getDefault(), "%.5f, %.5f",
                                    currentLocation.latitude, currentLocation.longitude)
                            else -> null
                        }
                        Text(statusTitle, style = MaterialTheme.typography.titleMedium)
                        if (statusDetail != null) {
                            Text(
                                statusDetail,
                                color = Palette.secondary,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (locating) CircularProgressIndicator(modifier = Modifier.width(20.dp), strokeWidth = 2.dp)
                }
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = {
                    manual = false
                    showCoordinates = false
                    selectedAddressSummary = ""
                    onLocate()
                }) {
                    Text(if (currentLocation == null) "Use my location" else "Refresh location",
                        color = Palette.primary)
                }
                TextButton(onClick = {
                    val next = !showCoordinates
                    showCoordinates = next
                    if (next) manual = true
                }) {
                    Text(if (showCoordinates) "Hide coordinates" else "Enter coordinates instead",
                        color = Palette.lilac)
                }
                if (showCoordinates) {
                    Text("Latitude −90 to 90 · Longitude −180 to 180. Use a decimal point.",
                        color = Palette.secondary, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(7.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            latitude,
                            {
                                latitude = it
                                manual = true
                                selectedAddressSummary = ""
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("Latitude") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                        )
                        OutlinedTextField(
                            longitude,
                            {
                                longitude = it
                                manual = true
                                selectedAddressSummary = ""
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("Longitude") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                note, { note = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text("A note about this place (optional)") }, minLines = 2, maxLines = 4
            )
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(13.dp))
                    .background(Palette.elevated)
                    .border(
                        1.dp,
                        if (autoPlayOnArrival) Palette.primary.copy(alpha = 0.6f) else Palette.border,
                        RoundedCornerShape(13.dp)
                    )
                    .clickable { autoPlayOnArrival = !autoPlayOnArrival }
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Always play on arrival",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (autoPlayOnArrival) Palette.primary else Palette.text
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (autoPlayOnArrival) {
                            "Pre-approved — this place's playlist will start automatically when you arrive."
                        } else {
                            "Send a notification asking if you want to play this place's playlist on arrival."
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Palette.secondary
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = autoPlayOnArrival,
                    onCheckedChange = { autoPlayOnArrival = it }
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        PrimaryButton(if (isEditing) "Save changes" else "Save this soundspot", {
            val point = if (manual) {
                val lat = latitude.trim().toDoubleOrNull()
                val lon = longitude.trim().toDoubleOrNull()
                if (lat != null && lon != null) GeoPoint(lat, lon) else null
            } else currentLocation
            onSave(
                PinInput(
                    title = title,
                    artist = artist,
                    place = place,
                    note = note,
                    url = url,
                    point = point,
                    autoPlayOnArrival = autoPlayOnArrival,
                    editPinId = draft.editPinId,
                    icon = selectedIcon,
                    collectionName = attachedCollectionName,
                    collectionTracks = attachedCollectionTracks
                )
            )
        }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        Text("Pins are saved on this device. All music plays directly in Soundtrail.",
            color = Palette.muted, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun AddressDropdownRow(match: AddressMatch, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Rounded.LocationOn,
            contentDescription = null,
            tint = Palette.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                match.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Palette.text
            )
            if (match.detail.isNotBlank()) {
                Text(
                    match.detail,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.secondary
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            Icons.Rounded.Add,
            contentDescription = "Use ${match.label}",
            tint = Palette.primary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun CollectionDropdownRow(
    collection: YouTubeMusicCollection,
    isAlbum: Boolean,
    onSelect: () -> Unit
) {
    val detail = buildList {
        if (collection.author.isNotBlank()) add(collection.author)
        if (collection.trackCount > 0) {
            add("${collection.trackCount} " + if (collection.trackCount == 1) "song" else "songs")
        } else if (collection.subtitle.isNotBlank()) {
            add(collection.subtitle)
        }
    }.joinToString(" · ")
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (isAlbum) Icons.Rounded.Album else Icons.Rounded.QueueMusic,
            contentDescription = null,
            tint = Palette.primary,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                collection.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Palette.text
            )
            if (detail.isNotBlank()) {
                Text(
                    detail,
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
            contentDescription = "Select ${collection.title}",
            tint = Palette.primary,
            modifier = Modifier.size(18.dp)
        )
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
