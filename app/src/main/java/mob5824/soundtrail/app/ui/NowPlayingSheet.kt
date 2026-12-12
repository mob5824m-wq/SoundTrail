package mob5824.soundtrail.app.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import mob5824.soundtrail.app.integrations.LyricsDocument
import mob5824.soundtrail.app.integrations.LyricsParser
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.playback.NowPlaying
import mob5824.soundtrail.app.playback.QueueState
import mob5824.soundtrail.app.playback.RepeatMode
import mob5824.soundtrail.app.playback.SleepTimerMath
import mob5824.soundtrail.app.playback.SleepTimerState
import java.util.Locale

private enum class SheetTab(val label: String) {
    QUEUE("Up Next"),
    LYRICS("Lyrics")
}

/**
 * All transport, queue, pin, sleep-timer, and lyrics callbacks driven by the expandable
 * Now-Playing sheet.
 */
internal data class PlayerSheetActions(
    val queueState: StateFlow<QueueState>,
    val onTogglePlay: () -> Unit,
    val onStop: () -> Unit,
    val onSkipNext: () -> Unit,
    val onSkipPrevious: () -> Unit,
    val onSeekTo: (Long) -> Unit,
    val onToggleShuffle: () -> Unit,
    val onCycleRepeat: () -> Unit,
    val onJumpToIndex: (Int) -> Unit,
    val onMoveItem: (Int, Int) -> Unit,
    val onRemoveItem: (Int) -> Unit,
    val onPinCurrentSong: () -> Unit,
    val onOpenSleepTimer: () -> Unit,
    val onlineLyricsEnabled: Boolean,
    val onEnableOnlineLyrics: (Boolean) -> Unit,
    val loadLyrics: suspend (NowPlaying) -> LyricsDocument?
)

/**
 * Full-screen expandable Now-Playing sheet opened by tapping [NowPlayingBar]: draggable seek
 * scrubber, Previous / Play / Next, Shuffle, Repeat (Off / All / One), 1-tap Pin Current Song,
 * Sleep Timer, reorderable Up Next queue, and live synced Lyrics.
 */
@Composable
internal fun NowPlayingSheet(
    nowPlayingFlow: StateFlow<NowPlaying?>,
    sleepTimerFlow: StateFlow<SleepTimerState>,
    actions: PlayerSheetActions,
    onClose: () -> Unit
) {
    val nowPlaying by nowPlayingFlow.collectAsState()
    val queue by actions.queueState.collectAsState()
    val sleepTimer by sleepTimerFlow.collectAsState()
    val active = nowPlaying

    LaunchedEffect(active == null) {
        if (active == null) onClose()
    }
    if (active == null) return

    var tab by rememberSaveable { mutableStateOf(SheetTab.QUEUE) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    var lyricsDoc by remember(active.itemId, actions.onlineLyricsEnabled) {
        mutableStateOf<LyricsDocument?>(null)
    }
    var lyricsLoading by remember(active.itemId, actions.onlineLyricsEnabled) {
        mutableStateOf(false)
    }

    LaunchedEffect(active.itemId, active.title, active.artist, actions.onlineLyricsEnabled, tab) {
        if (tab != SheetTab.LYRICS) return@LaunchedEffect
        lyricsLoading = true
        lyricsDoc = runCatching { actions.loadLyrics(active) }.getOrNull()
        lyricsLoading = false
    }

    val accent = when (active.provider) {
        MusicProvider.JELLYFIN -> Palette.jellyfin
        MusicProvider.YOUTUBE_MUSIC -> Palette.youTubeMusic
        null -> Palette.lilac
    }
    val liveFraction = if (active.durationMs > 0L) {
        (active.positionMs.toFloat() / active.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val displayedFraction = if (scrubbing) scrubFraction else liveFraction
    val displayedPositionMs = if (scrubbing && active.durationMs > 0L) {
        (scrubFraction * active.durationMs).toLong()
    } else {
        active.positionMs
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.background)
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Palette.elevated)
                    .border(1.dp, Palette.border.copy(alpha = .55f), CircleShape)
            ) {
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Collapse player",
                    tint = Palette.text
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Eyebrow("NOW PLAYING", color = accent)
                val queueSource = queue.current?.detail?.takeIf { it.isNotBlank() }
                    ?: active.provider?.label
                    ?: "On-device audio"
                Text(
                    queueSource,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = Palette.secondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            IconButton(
                onClick = {
                    actions.onStop()
                    onClose()
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Stop playback", tint = Palette.muted)
            }
        }

        Spacer(Modifier.height(14.dp))
        SurfaceCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProviderArtwork(
                    provider = active.provider,
                    modifier = Modifier.size(74.dp),
                    url = active.coverUrl,
                    localFile = active.coverLocalFile,
                    shape = RoundedCornerShape(18.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        active.title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        active.artist.ifBlank { active.provider?.label ?: "Local audio" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Palette.secondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (active.provider != null) {
                        Spacer(Modifier.height(6.dp))
                        ProviderPill(active.provider)
                    }
                }
            }

            if (active.error != null) {
                Spacer(Modifier.height(10.dp))
                Text(active.error, color = Palette.coral, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(12.dp))
            Slider(
                value = displayedFraction,
                onValueChange = { value ->
                    if (active.durationMs > 0L) {
                        scrubbing = true
                        scrubFraction = value.coerceIn(0f, 1f)
                    }
                },
                onValueChangeFinished = {
                    if (scrubbing && active.durationMs > 0L) {
                        val targetMs = (scrubFraction * active.durationMs).toLong()
                        actions.onSeekTo(targetMs)
                    }
                    scrubbing = false
                },
                enabled = active.durationMs > 0L && !active.buffering,
                colors = SliderDefaults.colors(
                    thumbColor = Palette.primary,
                    activeTrackColor = accent,
                    inactiveTrackColor = Palette.elevated
                )
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    formatSheetClock(displayedPositionMs),
                    color = Palette.secondary,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    if (active.durationMs > 0L) formatSheetClock(active.durationMs) else "--:--",
                    color = Palette.secondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = actions.onToggleShuffle) {
                    Icon(
                        Icons.Rounded.Shuffle,
                        contentDescription = if (queue.shuffleEnabled) "Shuffle on" else "Shuffle off",
                        tint = if (queue.shuffleEnabled) Palette.primary else Palette.muted
                    )
                }
                IconButton(onClick = actions.onSkipPrevious) {
                    Icon(
                        Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous track",
                        tint = Palette.text,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Palette.primary)
                        .clickable(enabled = !active.buffering && active.error == null) {
                            actions.onTogglePlay()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        active.buffering -> CircularProgressIndicator(
                            Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                            color = Palette.background
                        )
                        active.playing -> Icon(
                            Icons.Rounded.Pause,
                            contentDescription = "Pause",
                            tint = Palette.background,
                            modifier = Modifier.size(28.dp)
                        )
                        else -> Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = "Play",
                            tint = Palette.background,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                val canNext = queue.index < queue.entries.lastIndex ||
                    (queue.repeatMode == RepeatMode.ALL && queue.entries.isNotEmpty())
                IconButton(onClick = actions.onSkipNext, enabled = canNext) {
                    Icon(
                        Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        tint = if (canNext) Palette.text else Palette.muted,
                        modifier = Modifier.size(28.dp)
                    )
                }
                IconButton(onClick = actions.onCycleRepeat) {
                    val repeatIcon = if (queue.repeatMode == RepeatMode.ONE) {
                        Icons.Rounded.RepeatOne
                    } else {
                        Icons.Rounded.Repeat
                    }
                    val repeatTint = if (queue.repeatMode != RepeatMode.OFF) {
                        Palette.primary
                    } else {
                        Palette.muted
                    }
                    Icon(
                        repeatIcon,
                        contentDescription = "Repeat: ${queue.repeatMode.name.lowercase(Locale.ROOT)}",
                        tint = repeatTint
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val sleepBadge = SleepTimerMath.badgeLabel(sleepTimer)
                SheetActionPill(
                    icon = Icons.Rounded.LocationOn,
                    label = "Pin song here",
                    active = false,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onClose()
                        actions.onPinCurrentSong()
                    }
                )
                SheetActionPill(
                    icon = Icons.Rounded.Bedtime,
                    label = if (sleepBadge != null) "Sleep $sleepBadge" else "Sleep timer",
                    active = sleepTimer.active,
                    modifier = Modifier.weight(1f),
                    onClick = actions.onOpenSleepTimer
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.surface)
                .border(1.dp, Palette.border, RoundedCornerShape(14.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SheetTab.entries.forEach { entry ->
                val selected = tab == entry
                val countSuffix = if (entry == SheetTab.QUEUE && queue.entries.isNotEmpty()) {
                    " (${queue.entries.size})"
                } else ""
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Palette.primary else Color.Transparent)
                        .clickable { tab = entry }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        entry.label + countSuffix,
                        color = if (selected) Palette.background else Palette.secondary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        when (tab) {
            SheetTab.QUEUE -> QueuePane(
                queue = queue,
                onJump = actions.onJumpToIndex,
                onMove = actions.onMoveItem,
                onRemove = actions.onRemoveItem,
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
            SheetTab.LYRICS -> LyricsPane(
                nowPlaying = active,
                document = lyricsDoc,
                loading = lyricsLoading,
                onlineEnabled = actions.onlineLyricsEnabled,
                onEnableOnline = { actions.onEnableOnlineLyrics(true) },
                onSeekTo = actions.onSeekTo,
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun SheetActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .clip(shape)
            .background(if (active) Palette.lilac.copy(alpha = .18f) else Palette.elevated)
            .border(
                1.dp,
                if (active) Palette.lilac.copy(alpha = .6f) else Palette.border,
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (active) Palette.lilac else Palette.primary,
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (active) Palette.lilac else Palette.text,
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
private fun QueuePane(
    queue: QueueState,
    onJump: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (queue.entries.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("Queue is empty.", color = Palette.secondary)
        }
        return
    }
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        itemsIndexed(queue.entries, key = { index, item -> "$index:${item.mediaId}" }) { index, entry ->
            val current = index == queue.index
            val shape = RoundedCornerShape(13.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (current) Palette.primary.copy(alpha = .14f) else Palette.surface)
                    .border(
                        1.dp,
                        if (current) Palette.primary.copy(alpha = .6f) else Palette.border.copy(alpha = .4f),
                        shape
                    )
                    .clickable { onJump(index) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProviderArtwork(
                    provider = entry.provider,
                    modifier = Modifier.size(38.dp),
                    url = entry.url,
                    localFile = entry.localFile,
                    shape = RoundedCornerShape(10.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (current) Palette.primary else Palette.text,
                        style = MaterialTheme.typography.titleSmall
                    )
                    val sub = entry.subtitle
                    if (sub.isNotBlank()) {
                        Text(
                            sub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = Palette.secondary,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                if (index > 0) {
                    IconButton(
                        onClick = { onMove(index, index - 1) },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.Rounded.KeyboardArrowUp,
                            contentDescription = "Move ${entry.title} up",
                            tint = Palette.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (index < queue.entries.lastIndex) {
                    IconButton(
                        onClick = { onMove(index, index + 1) },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Move ${entry.title} down",
                            tint = Palette.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(
                    onClick = { onRemove(index) },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Remove ${entry.title} from queue",
                        tint = Palette.muted,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsPane(
    nowPlaying: NowPlaying,
    document: LyricsDocument?,
    loading: Boolean,
    onlineEnabled: Boolean,
    onEnableOnline: () -> Unit,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .clip(shape)
            .background(Palette.surface)
            .border(1.dp, Palette.border.copy(alpha = .45f), shape)
            .padding(14.dp)
    ) {
        when {
            loading -> {
                Row(
                    Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Looking up lyrics…", color = Palette.secondary)
                }
            }
            document == null || !document.hasContent -> {
                Column(
                    Modifier.align(Alignment.Center).padding(horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = Palette.lilac,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    if (!onlineEnabled) {
                        Text(
                            "No offline embedded lyrics",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Online synced lyrics (LRCLIB — free, open database, no account) are off " +
                                "by default so track titles stay on your phone unless you switch them on.",
                            color = Palette.secondary,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(10.dp))
                        TextButton(onClick = onEnableOnline) {
                            Text("Turn on LRCLIB synced lyrics", color = Palette.primary)
                        }
                    } else {
                        Text(
                            "No lyrics found for “${nowPlaying.title}”",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Checked local audio tags and LRCLIB.",
                            color = Palette.secondary,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            document.instrumental -> {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Instrumental track", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Source: ${document.source.label}",
                        color = Palette.muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            document.isSynced -> {
                val activeIndex = LyricsParser.activeLineIndex(document.lines, nowPlaying.positionMs)
                val listState = rememberLazyListState()
                LaunchedEffect(activeIndex) {
                    if (activeIndex >= 0) {
                        val target = (activeIndex - 2).coerceAtLeast(0)
                        runCatching { listState.animateScrollToItem(target) }
                    }
                }
                Column(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(document.lines) { idx, line ->
                            val isCurrent = idx == activeIndex
                            val isPast = activeIndex >= 0 && idx < activeIndex
                            val textColor = when {
                                isCurrent -> Palette.primary
                                isPast -> Palette.muted
                                else -> Palette.secondary
                            }
                            Text(
                                text = line.text.ifBlank { "♪" },
                                color = textColor,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                style = if (isCurrent) {
                                    MaterialTheme.typography.titleMedium
                                } else {
                                    MaterialTheme.typography.bodyMedium
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSeekTo(line.timeMs) }
                                    .padding(vertical = 4.dp, horizontal = 6.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Synced lyrics · ${document.source.label} · Tap any line to jump",
                        color = Palette.muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            else -> {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                ) {
                    Text(
                        document.plainText,
                        color = Palette.text,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Plain lyrics · ${document.source.label}",
                        color = Palette.muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

private fun formatSheetClock(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1_000L).coerceAtLeast(0L)
    return String.format(Locale.getDefault(), "%d:%02d", totalSeconds / 60, totalSeconds % 60)
}
