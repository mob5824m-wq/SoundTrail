package tech.egrie.soundtrail.ui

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
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import tech.egrie.soundtrail.AppState
import tech.egrie.soundtrail.integrations.MusicProvider
import tech.egrie.soundtrail.playback.SleepTimerMath
import tech.egrie.soundtrail.playback.SleepTimerMode
import java.util.Locale

internal enum class SettingsSection(val label: String) {
    ALL("All"),
    DISPLAY_AUDIO("Display & Audio"),
    SOURCES("Sources"),
    MOOD_AI("Mood & AI"),
    VOICE_PLACES("Voice & Places"),
    SYNC_DATA("Sync & Data")
}

/**
 * Unified Settings screen reachable from the top-right gear button in [BrandHeader] on every tab.
 *
 * Brings together every app preference, music source, model setting, voice/location automation,
 * offline audio manager, cloud sync control, backup snapshot, and listening history action in one
 * place, with quick category chips at the top.
 */
@Composable
internal fun SettingsScreen(
    state: AppState,
    lists: ListsActions,
    mood: MoodActions,
    assistant: AssistantActions,
    sleepTimer: SleepTimerActions,
    insights: InsightsActions,
    initialSection: SettingsSection = SettingsSection.ALL,
    onBack: () -> Unit,
    onLocate: () -> Unit,
    onSelectSearchProvider: (MusicProvider) -> Unit,
    onOpenYouTubeMusicSearch: () -> Unit,
    onSetYouTubePreferredClient: (String) -> Unit,
    onConnectJellyfin: (String, String, String) -> Unit,
    onDisconnectJellyfin: () -> Unit,
    onOpenJellyfin: () -> Unit,
    onOpenInsights: () -> Unit,
    backupBusy: Boolean,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    managedBackups: ManagedBackupControls,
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
    onDeleteCloudSyncAccount: () -> Unit,
    onSetListenBrainzEnabled: (Boolean) -> Unit,
    onSetListenBrainzNowPlaying: (Boolean) -> Unit,
    onSaveListenBrainzToken: (String) -> Unit,
    onClearListenBrainzPending: () -> Unit,
    onDisconnectListenBrainz: () -> Unit,
    onSetShowAlbumCovers: (Boolean) -> Unit,
    onNotice: (String) -> Unit
) {
    var section by rememberSaveable(initialSection) { mutableStateOf(initialSection) }
    var offlineAudioManagerOpen by rememberSaveable { mutableStateOf(false) }
    var confirmClearOfflineAudio by rememberSaveable { mutableStateOf(false) }
    var confirmClearHistory by rememberSaveable { mutableStateOf(false) }
    var historyVersion by remember { mutableStateOf(0) }

    fun shows(target: SettingsSection): Boolean =
        section == SettingsSection.ALL || section == target

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Palette.elevated)
                    .border(1.dp, Palette.border.copy(alpha = .55f), CircleShape)
            ) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = Palette.text)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Eyebrow("APP PREFERENCES")
                Text("Settings", style = MaterialTheme.typography.headlineLarge)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Every preference, music source, model, automation, backup, and privacy switch in one place.",
            color = Palette.secondary,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SettingsSection.entries.forEach { entry ->
                val selected = section == entry
                val chipShape = RoundedCornerShape(50)
                Text(
                    entry.label,
                    color = if (selected) Palette.background else Palette.secondary,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .clip(chipShape)
                        .background(if (selected) Palette.primary else Palette.elevated)
                        .border(
                            1.dp,
                            if (selected) Palette.primary else Palette.border,
                            chipShape
                        )
                        .clickable { section = entry }
                        .padding(horizontal = 13.dp, vertical = 7.dp)
                )
            }
        }

        if (shows(SettingsSection.DISPLAY_AUDIO)) {
            Spacer(Modifier.height(20.dp))
            SectionHeading("Display & playback")
            Spacer(Modifier.height(10.dp))
            AlbumCoversSettingsCard(
                showAlbumCovers = state.showAlbumCovers,
                onSetShowAlbumCovers = onSetShowAlbumCovers
            )
            Spacer(Modifier.height(12.dp))
            DefaultSearchSourceCard(
                selected = state.searchProvider,
                jellyfinConnected = state.jellyfinConnected,
                onSelect = onSelectSearchProvider
            )
            Spacer(Modifier.height(12.dp))
            SleepTimerSettingsCard(sleepTimer = sleepTimer)
            Spacer(Modifier.height(12.dp))
            OfflineAudioSettingsCard(
                state = state,
                onManage = { offlineAudioManagerOpen = true },
                onRequestClearAll = { confirmClearOfflineAudio = true }
            )
        }

        if (shows(SettingsSection.SOURCES)) {
            Spacer(Modifier.height(20.dp))
            SectionHeading("Music sources & scrobbling")
            Spacer(Modifier.height(10.dp))
            YouTubeMusicSettingsCard(
                preferredClient = state.youTubePreferredClient,
                onSetPreferredClient = onSetYouTubePreferredClient,
                onOpenYouTubeMusicSearch = onOpenYouTubeMusicSearch,
                initiallyExpanded = section == SettingsSection.SOURCES
            )
            Spacer(Modifier.height(12.dp))
            JellyfinSettingsCard(
                state = state,
                onConnectJellyfin = onConnectJellyfin,
                onDisconnectJellyfin = onDisconnectJellyfin,
                onOpenJellyfin = onOpenJellyfin,
                initiallyExpanded = section == SettingsSection.SOURCES && !state.jellyfinConnected
            )
            Spacer(Modifier.height(12.dp))
            ListenBrainzSettingsCard(
                state = state,
                onSetListenBrainzEnabled = onSetListenBrainzEnabled,
                onSetListenBrainzNowPlaying = onSetListenBrainzNowPlaying,
                onSaveListenBrainzToken = onSaveListenBrainzToken,
                onClearListenBrainzPending = onClearListenBrainzPending,
                onDisconnectListenBrainz = onDisconnectListenBrainz
            )
        }

        if (shows(SettingsSection.MOOD_AI)) {
            Spacer(Modifier.height(20.dp))
            SectionHeading("Mood engine & personalization")
            Spacer(Modifier.height(10.dp))
            TasteCard(state = state, actions = mood)
            Spacer(Modifier.height(12.dp))
            MoodTagLookupCard(mood = state.mood, actions = mood)
            Spacer(Modifier.height(12.dp))
            MoodReadingCard(mood = state.mood, actions = mood, onNotice = onNotice)
        }

        if (shows(SettingsSection.VOICE_PLACES)) {
            Spacer(Modifier.height(20.dp))
            SectionHeading("Voice, location & automations")
            Spacer(Modifier.height(10.dp))
            VoiceSettingsCard(state = state, assistant = assistant)
            Spacer(Modifier.height(12.dp))
            LocationSettingsCard(state = state, onLocate = onLocate)
            Spacer(Modifier.height(12.dp))
            WatchCard(state = state, actions = lists)
            Spacer(Modifier.height(12.dp))
            AutomationsSettingsCard(
                state = state,
                lists = lists,
                onNotice = onNotice
            )
        }

        if (shows(SettingsSection.SYNC_DATA)) {
            Spacer(Modifier.height(20.dp))
            SectionHeading("Cloud sync, backups & history")
            Spacer(Modifier.height(10.dp))
            CloudSyncSettingsCard(
                state = state,
                syncBusy = state.syncBusy,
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
            Spacer(Modifier.height(12.dp))
            BackupSettingsCard(
                backupBusy = backupBusy,
                onExportBackup = onExportBackup,
                onImportBackup = onImportBackup,
                managedBackups = managedBackups
            )
            Spacer(Modifier.height(12.dp))
            val recap = remember(state.pins, state.playlists, state.trails, historyVersion) {
                insights.buildRecap()
            }
            PlayHistorySettingsCard(
                totalPins = recap.totalPins,
                totalPlaylists = state.playlists.size,
                totalTrails = recap.totalTrails,
                totalLocalPlays = recap.totalLocalPlays,
                onOpenInsights = onOpenInsights,
                onRequestClearHistory = { confirmClearHistory = true }
            )
            Spacer(Modifier.height(12.dp))
            PrivacySummaryCard()
        }

        Spacer(Modifier.height(28.dp))
    }

    if (offlineAudioManagerOpen) {
        OfflineAudioManagerDialog(
            state = state,
            onDismiss = { if (!state.offlineAudioBusy) offlineAudioManagerOpen = false },
            onRemoveFile = lists.onRemoveOfflineFile,
            onRequestClearAll = { confirmClearOfflineAudio = true }
        )
    }
    if (confirmClearOfflineAudio) {
        AlertDialog(
            onDismissRequest = { if (!state.offlineAudioBusy) confirmClearOfflineAudio = false },
            title = { Text("Remove all offline audio?") },
            text = {
                Text(
                    "This deletes ${state.offlineAudioFiles.size} files " +
                        "(${formatAudioStorage(state.audioStorageBytes)}) from this device. " +
                        "Playlist songs and their online links stay; they just won't be available offline."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearOfflineAudio = false
                        lists.onClearAllOfflineAudio()
                    },
                    enabled = !state.offlineAudioBusy
                ) { Text("Remove all", color = Palette.coral) }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmClearOfflineAudio = false },
                    enabled = !state.offlineAudioBusy
                ) { Text("Cancel") }
            },
            containerColor = Palette.elevated
        )
    }
    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("Clear local play history?") },
            text = {
                Text(
                    "Removes recorded play counts from this device's Sound Map recap. " +
                        "Your pins, playlists, trails, and ListenBrainz settings are untouched."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearHistory = false
                        insights.onClearPlayHistory()
                        historyVersion += 1
                    }
                ) { Text("Clear history", color = Palette.coral) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearHistory = false }) { Text("Cancel") }
            },
            containerColor = Palette.elevated
        )
    }
}

@Composable
private fun DefaultSearchSourceCard(
    selected: MusicProvider,
    jellyfinConnected: Boolean,
    onSelect: (MusicProvider) -> Unit
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(43.dp)
                    .background(Palette.primary.copy(alpha = .15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Search, null, tint = Palette.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Default search source", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (selected == MusicProvider.YOUTUBE_MUSIC) "YouTube Music · no account needed"
                    else if (jellyfinConnected) "Jellyfin · your connected server"
                    else "Jellyfin · connect a server below to search",
                    color = Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MusicProvider.entries.forEach { provider ->
                val chosen = provider == selected
                val accent = when (provider) {
                    MusicProvider.YOUTUBE_MUSIC -> Palette.youTubeMusic
                    MusicProvider.JELLYFIN -> Palette.jellyfin
                }
                val shape = RoundedCornerShape(13.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(if (chosen) accent.copy(alpha = .18f) else Palette.elevated)
                        .border(
                            1.dp,
                            if (chosen) accent.copy(alpha = .7f) else Palette.border,
                            shape
                        )
                        .clickable { onSelect(provider) }
                        .padding(vertical = 11.dp, horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        provider.label,
                        color = if (chosen) accent else Palette.secondary,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Controls which catalogue opens by default on the Search tab. You can still switch " +
                "between YouTube Music and Jellyfin anytime while searching.",
            color = Palette.muted,
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
private fun SleepTimerSettingsCard(sleepTimer: SleepTimerActions) {
    val timerState by sleepTimer.state.collectAsState()
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(43.dp)
                    .background(Palette.lilac.copy(alpha = .16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Bedtime, null, tint = Palette.lilac)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Sleep timer", style = MaterialTheme.typography.titleLarge)
                Text(
                    SleepTimerMath.statusText(timerState),
                    color = if (timerState.active) Palette.lilac else Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (timerState.active) {
                TextButton(onClick = sleepTimer.onCancel) {
                    Text("Off", color = Palette.coral)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SleepTimerMath.presetMinutes.forEach { minutes ->
                val activePreset = timerState.mode == SleepTimerMode.DURATION &&
                    timerState.totalMs == minutes * 60_000L
                val shape = RoundedCornerShape(12.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(
                            if (activePreset) Palette.lilac.copy(alpha = .2f) else Palette.elevated
                        )
                        .border(
                            1.dp,
                            if (activePreset) Palette.lilac else Palette.border,
                            shape
                        )
                        .clickable { sleepTimer.onSelectMinutes(minutes) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "${minutes}m",
                        color = if (activePreset) Palette.lilac else Palette.text,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val endSelected = timerState.mode == SleepTimerMode.END_OF_TRACK
        val endShape = RoundedCornerShape(12.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .clip(endShape)
                .background(if (endSelected) Palette.lilac.copy(alpha = .18f) else Palette.elevated)
                .border(
                    1.dp,
                    if (endSelected) Palette.lilac.copy(alpha = .65f) else Palette.border,
                    endShape
                )
                .clickable(onClick = sleepTimer.onEndOfTrack)
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "Pause at end of current track",
                color = if (endSelected) Palette.lilac else Palette.text,
                style = MaterialTheme.typography.titleSmall
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Gently fades volume down over the final 15 seconds before pausing playback.",
            color = Palette.muted,
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
private fun OfflineAudioSettingsCard(
    state: AppState,
    onManage: () -> Unit,
    onRequestClearAll: () -> Unit
) {
    val blocked = state.offlineAudioBusy || state.syncBusy || state.backupBusy ||
        state.jellyfinDownloads.isNotEmpty()
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(43.dp)
                    .background(Palette.primary.copy(alpha = .15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.AudioFile, null, tint = Palette.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Offline audio storage", style = MaterialTheme.typography.titleLarge)
                Text(
                    "${state.offlineAudioFiles.size} " +
                        "${if (state.offlineAudioFiles.size == 1) "file" else "files"} · " +
                        "${formatAudioStorage(state.audioStorageBytes)} on this device",
                    color = Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Local audio attached to playlists and offline Jellyfin downloads live in private app " +
                "storage and are never uploaded to cloud sync.",
            color = Palette.muted,
            style = MaterialTheme.typography.labelMedium
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onManage) {
                Text("Manage files", color = Palette.primary)
            }
            if (state.offlineAudioFiles.isNotEmpty()) {
                TextButton(
                    onClick = onRequestClearAll,
                    enabled = !blocked
                ) {
                    Text("Remove all…", color = Palette.coral)
                }
            }
        }
    }
}

@Composable
private fun VoiceSettingsCard(
    state: AppState,
    assistant: AssistantActions
) {
    val speakReplies = state.assistant.speakReplies
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(43.dp)
                    .background(Palette.primary.copy(alpha = .15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (speakReplies) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                    null,
                    tint = if (speakReplies) Palette.primary else Palette.muted
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Spoken Ask replies", style = MaterialTheme.typography.titleLarge)
                Text(
                    when {
                        !assistant.speakerAvailable -> "Speech synthesis unavailable on this device"
                        speakReplies -> "On · reads Ask answers out loud"
                        else -> "Off · replies stay on screen only"
                    },
                    color = if (speakReplies && assistant.speakerAvailable) Palette.primary else Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Switch(
                checked = speakReplies,
                onCheckedChange = assistant.onSetSpeakReplies
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Mic,
                null,
                tint = if (assistant.micAvailable) Palette.primary else Palette.muted,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (assistant.micAvailable) "Voice input available on the Ask tab (microphone opens only when tapped)."
                else "No system speech recognizer found; typed requests still work on the Ask tab.",
                color = Palette.muted,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun LocationSettingsCard(
    state: AppState,
    onLocate: () -> Unit
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(43.dp)
                    .background(Palette.primary.copy(alpha = .15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (state.locating) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.LocationOn, null, tint = Palette.primary)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Current location fix", style = MaterialTheme.typography.titleLarge)
                Text(
                    state.location?.let {
                        String.format(Locale.US, "%.4f, %.4f", it.latitude, it.longitude)
                    } ?: "Not requested yet · sort pins by distance or drop nearby spots",
                    color = Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            TextButton(onClick = onLocate, enabled = !state.locating) {
                Text(if (state.location == null) "Locate" else "Refresh", color = Palette.primary)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "GPS is read on demand through Android's platform LocationManager (no Google Play " +
                "services) and never leaves this device unencrypted.",
            color = Palette.muted,
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
private fun AutomationsSettingsCard(
    state: AppState,
    lists: ListsActions,
    onNotice: (String) -> Unit
) {
    var creatingRule by rememberSaveable { mutableStateOf(false) }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(43.dp)
                    .background(Palette.lilac.copy(alpha = .16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Schedule, null, tint = Palette.lilac)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Automation rules", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (state.automations.isEmpty()) "No rules saved yet"
                    else "${state.automations.count { it.enabled }} of ${state.automations.size} active",
                    color = Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            TextButton(onClick = { creatingRule = !creatingRule }) {
                Text(if (creatingRule) "Close" else "+ New", color = Palette.primary)
            }
        }
        if (state.automations.isEmpty() && !creatingRule) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Point a playlist at a saved place, GPS motion (walking, running, driving), or " +
                    "a time window. Triggers cool down for 15 minutes; location stays on-device.",
                color = Palette.muted,
                style = MaterialTheme.typography.labelMedium
            )
        }
        if (state.automations.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            state.automations.forEach { rule ->
                val playlistName = state.playlists
                    .firstOrNull { it.id == rule.playlistId }?.name ?: "missing playlist"
                AutomationRow(
                    rule = rule,
                    playlistName = playlistName,
                    onToggle = { lists.onSaveRule(rule.copy(enabled = !rule.enabled)) },
                    onDelete = { lists.onDeleteRule(rule.id) }
                )
            }
        }
        if (creatingRule) {
            Spacer(Modifier.height(10.dp))
            RuleForm(
                state = state,
                onNotice = onNotice,
                onSave = { rule ->
                    lists.onSaveRule(rule)
                    creatingRule = false
                }
            )
        }
    }
}

@Composable
private fun PlayHistorySettingsCard(
    totalPins: Int,
    totalPlaylists: Int,
    totalTrails: Int,
    totalLocalPlays: Int,
    onOpenInsights: () -> Unit,
    onRequestClearHistory: () -> Unit
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(43.dp)
                    .background(Palette.coral.copy(alpha = .16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Insights, null, tint = Palette.coral)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Sound Map & play history", style = MaterialTheme.typography.titleLarge)
                Text(
                    "$totalPins pins · $totalPlaylists playlists · $totalTrails trails · $totalLocalPlays local plays",
                    color = Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Recap statistics are computed strictly on-device from your library and local plays.",
            color = Palette.muted,
            style = MaterialTheme.typography.labelMedium
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onOpenInsights) {
                Text("Open Sound Map recap", color = Palette.primary)
            }
            if (totalLocalPlays > 0) {
                TextButton(onClick = onRequestClearHistory) {
                    Text("Clear play history…", color = Palette.coral)
                }
            }
        }
    }
}
