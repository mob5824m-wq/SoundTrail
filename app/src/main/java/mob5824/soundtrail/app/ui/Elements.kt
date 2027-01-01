package mob5824.soundtrail.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mob5824.soundtrail.app.R
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.integrations.CoverArtLoader
import mob5824.soundtrail.app.integrations.CoverArtPolicy
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.integrations.TrackResult
import mob5824.soundtrail.app.playback.NowPlaying
import mob5824.soundtrail.app.playback.SleepTimerMath
import mob5824.soundtrail.app.playback.SleepTimerMode
import mob5824.soundtrail.app.playback.SleepTimerState
import java.util.Locale

internal val cardShape = RoundedCornerShape(18.dp)

/** Controls whether album cover images are loaded and rendered anywhere in the UI. */
internal val LocalShowAlbumCovers = compositionLocalOf { CoverArtPolicy.DEFAULT_SHOW_ALBUM_COVERS }

/** Provided by the app shell so every tab's header carries a one-tap Settings button. */
internal val LocalOpenSettings = compositionLocalOf<(() -> Unit)?> { null }

/**
 * Loads a song's square cover bitmap from [CoverArtLoader] while [LocalShowAlbumCovers] is on,
 * returning null immediately (with zero network calls) when album covers are switched off.
 */
@Composable
internal fun rememberCoverBitmap(url: String?, localFile: String? = null): ImageBitmap? {
    val showCovers = LocalShowAlbumCovers.current
    if (!showCovers) return null
    val context = LocalContext.current
    val loader = remember(context) { CoverArtLoader.shared(context) }
    val key = remember(url, localFile) { CoverArtPolicy.cacheKey(url, localFile) } ?: return null
    var bitmap by remember(key, showCovers) {
        mutableStateOf(loader.peek(url, localFile)?.asImageBitmap())
    }
    LaunchedEffect(key, showCovers) {
        if (bitmap == null) {
            bitmap = loader.load(url, localFile)?.asImageBitmap()
        }
    }
    return bitmap
}

/**
 * Loads an ephemeral YouTube Music playlist cover thumbnail in memory while [LocalShowAlbumCovers]
 * is on, returning null immediately (with zero network calls) when album covers are switched off.
 */
@Composable
internal fun rememberYouTubeThumbnailBitmap(thumbnailUrl: String?): ImageBitmap? {
    val showCovers = LocalShowAlbumCovers.current
    if (!showCovers) return null
    val context = LocalContext.current
    val loader = remember(context) { CoverArtLoader.shared(context) }
    val key = remember(thumbnailUrl) { CoverArtPolicy.youTubeThumbnailKey(thumbnailUrl) } ?: return null
    var bitmap by remember(key, showCovers) {
        mutableStateOf(loader.peekYouTubeThumbnail(thumbnailUrl)?.asImageBitmap())
    }
    LaunchedEffect(key, showCovers) {
        if (bitmap == null) {
            bitmap = loader.loadYouTubeThumbnail(thumbnailUrl)?.asImageBitmap()
        }
    }
    return bitmap
}

/**
 * The app's mark and its name, at the top of every tab.
 *
 * The mark is the launcher icon's own drawable rather than a second, hand-drawn copy of it:
 * `tools/build_icon.py` generates that file — the pin with the note knocked out of it and two
 * ripples — and CI fails if it ever drifts from the generator, so the logo in the app and the
 * icon on the home screen are the same artwork by construction. The icon carries the adaptive
 * icon's safe-zone padding and its tile is the colour of the app's own background, so what shows
 * here is the pin itself, sitting where the old hand-made circle used to.
 */
@Composable
internal fun BrandHeader() {
    val openSettings = LocalOpenSettings.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(R.drawable.ic_soundtrail),
            contentDescription = null,
            modifier = Modifier.size(34.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text("soundtrail", style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold, letterSpacing = (-0.7f).sp)
        if (openSettings != null) {
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = openSettings,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Palette.elevated)
                    .border(1.dp, Palette.border.copy(alpha = .55f), CircleShape)
            ) {
                Icon(
                    Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = Palette.text,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
internal fun Eyebrow(text: String, color: Color = Palette.primary) {
    Text(text.uppercase(Locale.ROOT), style = MaterialTheme.typography.labelMedium,
        letterSpacing = 1.7f.sp, color = color)
}

@Composable
internal fun SectionHeading(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(action, color = Palette.primary, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
internal fun SurfaceCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(cardShape).background(Palette.surface)
            .border(1.dp, Palette.border.copy(alpha = .42f), cardShape).padding(16.dp),
        content = content
    )
}

@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(15.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Palette.primary, contentColor = Palette.background,
            disabledContainerColor = Palette.elevated, disabledContentColor = Palette.muted
        )
    ) { Text(text, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
internal fun SubtleButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(15.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Palette.surface, contentColor = Palette.text,
            disabledContainerColor = Palette.elevated, disabledContentColor = Palette.muted
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, Palette.border)
    ) { Text(text, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
internal fun ProviderArtwork(
    provider: MusicProvider?,
    modifier: Modifier = Modifier,
    url: String? = null,
    localFile: String? = null,
    shape: Shape = RoundedCornerShape(15.dp)
) {
    val cover = rememberCoverBitmap(url = url, localFile = localFile)
    val gradient = when (provider) {
        MusicProvider.JELLYFIN -> listOf(Color(0xFF2E2440), Color(0xFF7A4E9B))
        MusicProvider.YOUTUBE_MUSIC -> listOf(Color(0xFF3A1A1A), Color(0xFFCC3333))
        null -> listOf(Color(0xFF2A263D), Color(0xFF6B5B95))
    }
    Box(
        modifier.size(55.dp).clip(shape)
            .background(Brush.linearGradient(gradient)),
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
            Icon(Icons.Rounded.MusicNote, null, tint = Palette.text, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
internal fun ProviderPill(provider: MusicProvider) {
    val color = when (provider) {
        MusicProvider.JELLYFIN -> Palette.jellyfin
        MusicProvider.YOUTUBE_MUSIC -> Palette.youTubeMusic
    }
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = .13f))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(provider.label, color = color, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun PinCard(
    pin: MusicPin,
    distanceMeters: Double?,
    onPlay: () -> Unit,
    onMap: () -> Unit,
    onDelete: () -> Unit,
    onToggleAutoPlay: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProviderArtwork(pin.provider, url = pin.url)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(pin.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium)
                Text(pin.artist.ifBlank { pin.provider.label }, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium)
            }
            IconButton(onClick = onPlay, modifier = Modifier.size(42.dp).background(Palette.primary, CircleShape)) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Play ${pin.title} in Soundtrail",
                    tint = Palette.background)
            }
            if (onClose != null) {
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Close pin card",
                        tint = Palette.muted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(15.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProviderPill(pin.provider)
            if (pin.autoPlayOnArrival || onToggleAutoPlay != null) {
                Spacer(Modifier.width(6.dp))
                val pillShape = RoundedCornerShape(50)
                val approved = pin.autoPlayOnArrival
                val toggleMod = if (onToggleAutoPlay != null) {
                    Modifier.clickable(onClick = onToggleAutoPlay)
                } else {
                    Modifier
                }
                Box(
                    Modifier
                        .clip(pillShape)
                        .background(
                            if (approved) Palette.primary.copy(alpha = .16f) else Palette.elevated
                        )
                        .border(
                            1.dp,
                            if (approved) Palette.primary.copy(alpha = .65f) else Palette.border,
                            pillShape
                        )
                        .then(toggleMod)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        if (approved) "✓ Always play" else "Ask on arrival",
                        color = if (approved) Palette.primary else Palette.secondary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Icon(Icons.Rounded.LocationOn, null, tint = Palette.primary, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(3.dp))
            Text(distanceMeters?.let(::formatDistance) ?: "Saved place", color = Palette.secondary,
                style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(pin.place, style = MaterialTheme.typography.bodyMedium, color = Palette.text, modifier = Modifier.weight(1f))
            if (pin.icon != mob5824.soundtrail.app.data.PinIcon.DEFAULT) {
                Spacer(Modifier.width(8.dp))
                Text(
                    pin.icon.label,
                    color = Palette.lilac,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Palette.lilac.copy(alpha = 0.14f))
                        .border(1.dp, Palette.lilac.copy(alpha = 0.5f), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        if (pin.note.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(pin.note, style = MaterialTheme.typography.bodyMedium, color = Palette.secondary,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val actionPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.End
        ) {
            if (onEdit != null) {
                TextButton(onClick = onEdit, contentPadding = actionPadding) {
                    Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(15.dp), tint = Palette.primary)
                    Spacer(Modifier.width(4.dp))
                    Text("Edit", color = Palette.primary, maxLines = 1, softWrap = false)
                }
            }
            if (onShare != null) {
                TextButton(onClick = onShare, contentPadding = actionPadding) {
                    Icon(Icons.Rounded.Share, null, modifier = Modifier.size(15.dp), tint = Palette.lilac)
                    Spacer(Modifier.width(4.dp))
                    Text("Share", color = Palette.lilac, maxLines = 1, softWrap = false)
                }
            }
            TextButton(onClick = onMap, contentPadding = actionPadding) {
                Text("View place", color = Palette.secondary, maxLines = 1, softWrap = false)
            }
            TextButton(onClick = onDelete, contentPadding = actionPadding) {
                Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(16.dp), tint = Palette.muted)
                Spacer(Modifier.width(4.dp))
                Text("Remove", color = Palette.muted, maxLines = 1, softWrap = false)
            }
        }
    }
}

/**
 * One search result from the listener's own Jellyfin server.
 *
 * Tapping the row pins the song — that is what the app is for. [onPlay] starts it straight away,
 * which the Search tab wires up so a result can be heard before it is pinned; every row plays
 * here, because every row comes from a server the listener signed in to.
 */
@Composable
internal fun TrackRow(
    track: TrackResult,
    onPin: () -> Unit,
    onPlay: (() -> Unit)? = null,
    onQueue: (() -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.surface)
            .clickable(onClick = onPin).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ProviderArtwork(track.provider, Modifier.size(46.dp), url = track.url)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
            Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = Palette.secondary)
        }
        if (onPlay != null) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(Palette.elevated)
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.PlayArrow, contentDescription = "Play ${track.title} in ${track.provider.label}",
                    tint = Palette.primary, modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
        }
        if (onQueue != null) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(Palette.elevated)
                    .clickable(onClick = onQueue),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.QueueMusic,
                    contentDescription = "Add ${track.title} to queue",
                    tint = Palette.lilac,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
        }
        Icon(Icons.Rounded.Add, contentDescription = "Pin ${track.title}", tint = Palette.primary)
        Spacer(Modifier.width(5.dp))
    }
}

internal fun formatDistance(meters: Double): String = if (meters < 1_000) {
    "${meters.toInt()} m away"
} else {
    String.format(Locale.getDefault(), "%.1f km away", meters / 1_000)
}

/**
 * The bar above the tabs while a song plays directly in Soundtrail. The same
 * playback also lives behind PlaybackService's notification, so controls here and in the
 * notification shade always act on one player.
 */
@Composable
internal fun NowPlayingBar(
    nowPlaying: NowPlaying,
    onToggle: () -> Unit,
    onStop: () -> Unit,
    sleepTimer: SleepTimerState = SleepTimerState(),
    onOpenSleepTimer: (() -> Unit)? = null,
    onSkipNext: (() -> Unit)? = null,
    onExpand: (() -> Unit)? = null
) {
    val fraction = if (nowPlaying.durationMs > 0L) {
        (nowPlaying.positionMs.toFloat() / nowPlaying.durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    // A song with no provider is one the listener attached themselves, so it gets the app's own
    // accent rather than a server's colour.
    val providerColor = when (nowPlaying.provider) {
        mob5824.soundtrail.app.integrations.MusicProvider.JELLYFIN -> Palette.jellyfin
        mob5824.soundtrail.app.integrations.MusicProvider.YOUTUBE_MUSIC -> Palette.youTubeMusic
        null -> Palette.lilac
    }
    val sleepBadge = SleepTimerMath.badgeLabel(sleepTimer)
    val barModifier = if (onExpand != null) {
        Modifier.fillMaxWidth().background(Palette.surface)
            .border(1.dp, Palette.border.copy(alpha = .7f))
            .clickable(onClick = onExpand)
    } else {
        Modifier.fillMaxWidth().background(Palette.surface)
            .border(1.dp, Palette.border.copy(alpha = .7f))
    }
    Column(barModifier) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(Palette.elevated)) {
            Box(Modifier.fillMaxWidth(fraction).height(3.dp).background(providerColor))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val cover = rememberCoverBitmap(
                url = nowPlaying.coverUrl,
                localFile = nowPlaying.coverLocalFile
            )
            Box(
                Modifier.size(38.dp)
                    .clip(if (cover != null) RoundedCornerShape(10.dp) else CircleShape)
                    .background(providerColor.copy(alpha = .18f)),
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
                    Icon(Icons.Rounded.MusicNote, null, tint = providerColor,
                        modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(nowPlaying.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium)
                val detail = nowPlaying.error ?: listOfNotNull(
                    nowPlaying.artist.takeIf(String::isNotBlank),
                    if (nowPlaying.buffering) "Buffering…" else playbackTime(nowPlaying),
                    if (sleepTimer.fading) "Fading out" else sleepBadge?.let { "Sleep $it" }
                ).joinToString(" · ")
                Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (nowPlaying.error != null) Palette.coral else Palette.secondary,
                    style = MaterialTheme.typography.labelMedium)
            }
            if (onExpand != null) {
                Icon(
                    Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "Expand player and queue",
                    tint = Palette.muted,
                    modifier = Modifier.size(19.dp)
                )
            }
            if (onOpenSleepTimer != null) {
                IconButton(onClick = onOpenSleepTimer, Modifier.size(36.dp)) {
                    Icon(
                        Icons.Rounded.Bedtime,
                        contentDescription = "Sleep timer",
                        tint = if (sleepTimer.active) Palette.lilac else Palette.muted,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            if (nowPlaying.buffering) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
            } else if (nowPlaying.error == null) {
                IconButton(onClick = onToggle, Modifier.size(38.dp)) {
                    if (nowPlaying.playing) {
                        Icon(Icons.Rounded.Pause, "Pause ${nowPlaying.title}", tint = Palette.primary)
                    } else {
                        Icon(Icons.Rounded.PlayArrow, "Play ${nowPlaying.title}", tint = Palette.primary)
                    }
                }
            }
            if (onSkipNext != null) {
                IconButton(onClick = onSkipNext, Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Next track", tint = Palette.secondary)
                }
            }
            IconButton(onClick = onStop, Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Close, "Stop playback", tint = Palette.muted)
            }
        }
    }
}

@Composable
internal fun SleepTimerDialog(
    state: SleepTimerState,
    onSelectMinutes: (Int) -> Unit,
    onEndOfTrack: () -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.surface,
        title = { Text("Sleep timer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    SleepTimerMath.statusText(state),
                    color = if (state.active) Palette.lilac else Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(4.dp))
                SleepTimerMath.presetMinutes.chunked(2).forEach { pair ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { minutes ->
                            val shape = RoundedCornerShape(12.dp)
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(shape)
                                    .background(Palette.elevated)
                                    .border(1.dp, Palette.border, shape)
                                    .clickable {
                                        onSelectMinutes(minutes)
                                        onDismiss()
                                    }
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("$minutes min", style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
                val endSelected = state.mode == SleepTimerMode.END_OF_TRACK
                val endShape = RoundedCornerShape(12.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(endShape)
                        .background(if (endSelected) Palette.lilac.copy(alpha = 0.18f) else Palette.elevated)
                        .border(
                            1.dp,
                            if (endSelected) Palette.lilac.copy(alpha = 0.6f) else Palette.border,
                            endShape
                        )
                        .clickable {
                            onEndOfTrack()
                            onDismiss()
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "End of current track",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (endSelected) Palette.lilac else Palette.text
                    )
                }
                if (state.active) {
                    TextButton(
                        onClick = {
                            onCancelTimer()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Turn off sleep timer", color = Palette.coral)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

private fun playbackTime(nowPlaying: NowPlaying): String = if (nowPlaying.durationMs <= 0L) {
    formatClock(nowPlaying.positionMs)
} else {
    "${formatClock(nowPlaying.positionMs)} / ${formatClock(nowPlaying.durationMs)}"
}

private fun formatClock(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1_000L).coerceAtLeast(0L)
    return String.format(Locale.getDefault(), "%d:%02d", totalSeconds / 60, totalSeconds % 60)
}
