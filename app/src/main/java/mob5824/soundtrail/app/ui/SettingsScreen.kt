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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import mob5824.soundtrail.app.AppState
import mob5824.soundtrail.app.automation.HomePlace
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.integrations.AddressGeocoder
import mob5824.soundtrail.app.integrations.AddressMatch
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.playback.SleepTimerMath
import mob5824.soundtrail.app.playback.SleepTimerMode
import mob5824.soundtrail.app.update.AppUpdatePhase
import mob5824.soundtrail.app.update.AppUpdatePolicy
import mob5824.soundtrail.app.update.AppUpdateUiState
import mob5824.soundtrail.app.update.CertificateCheck
import mob5824.soundtrail.app.update.SignerTrustKind
import java.util.Locale

internal data class AppUpdateActions(
    val onCheckForUpdates: () -> Unit = {},
    val onDownloadAndVerify: () -> Unit = {},
    val onInstallVerified: () -> Unit = {},
    val onSetAutoCheck: (Boolean) -> Unit = {},
    val onSetAutoDownload: (Boolean) -> Unit = {}
)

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
    onSetOnlineLyricsEnabled: (Boolean) -> Unit = {},
    onSetPinArrivalAlerts: (Boolean) -> Unit = {},
    onTogglePinAutoPlay: (String) -> Unit = {},
    onSaveHomePlace: (GeoPoint, String, Double) -> Boolean = { _, _, _ -> false },
    onClearHomePlace: () -> Unit = {},
    onSetTimeRulesOnlyAtHome: (Boolean) -> Unit = {},
    onSearchAddresses: suspend (String, Boolean) -> List<AddressMatch> = { _, _ -> emptyList() },
    appUpdateActions: AppUpdateActions = AppUpdateActions(),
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
            LyricsSettingsCard(
                onlineLyricsEnabled = state.onlineLyricsEnabled,
                onSetOnlineLyricsEnabled = onSetOnlineLyricsEnabled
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
            HomeSettingsCard(
                state = state,
                onLocate = onLocate,
                onSearchAddresses = onSearchAddresses,
                onSaveHomePlace = onSaveHomePlace,
                onClearHomePlace = onClearHomePlace,
                onSetTimeRulesOnlyAtHome = onSetTimeRulesOnlyAtHome,
                onNotice = onNotice
            )
            Spacer(Modifier.height(12.dp))
            LocationSettingsCard(state = state, onLocate = onLocate)
            Spacer(Modifier.height(12.dp))
            PinArrivalSettingsCard(
                state = state,
                onSetPinArrivalAlerts = onSetPinArrivalAlerts,
                onToggleWatch = lists.onToggleWatch,
                onTogglePinAutoPlay = onTogglePinAutoPlay
            )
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
            SectionHeading("Updates, cloud sync, backups & history")
            Spacer(Modifier.height(10.dp))
            AppUpdateSettingsCard(
                update = state.appUpdate,
                actions = appUpdateActions
            )
            Spacer(Modifier.height(12.dp))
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
                shareAnonymousAnalytics = state.shareAnonymousAnalytics,
                syncEffectiveServer = state.syncEffectiveServer,
                onSetShareAnonymousAnalytics = insights.onSetShareAnonymousAnalytics,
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
                if (assistant.micAvailable) {
                    "Voice input available on the Ask tab (microphone opens only when tapped or when Car Play wake word is turned on)."
                } else {
                    "No system speech recognizer found; typed requests still work on the Ask tab."
                },
                color = Palette.muted,
                style = MaterialTheme.typography.labelMedium
            )
        }
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .background(
                        if (state.carWakeStatus.active) Palette.primary.copy(alpha = .18f)
                        else Palette.elevated,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.DirectionsCar,
                    null,
                    tint = if (state.carWakeStatus.active) Palette.primary else Palette.muted
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Car Play wake word", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (state.carWakeStatus.active) {
                        "Active · listening for “Sound Trail” or “SoundTrail”"
                    } else {
                        "Off · hands-free requests with “Sound Trail” or “SoundTrail”"
                    },
                    color = if (state.carWakeStatus.active) Palette.primary else Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Switch(
                checked = state.carWakeStatus.active,
                enabled = assistant.micAvailable || state.carWakeStatus.active,
                onCheckedChange = assistant.onToggleCarWakeWord
            )
        }
        if (assistant.micAvailable) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-start with Android Auto", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Turn on the “Sound Trail” wake word automatically when your car connects.",
                        color = Palette.secondary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Switch(
                    checked = state.carAutoStartWakeWord,
                    onCheckedChange = assistant.onSetCarAutoStartWakeWord
                )
            }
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
private fun HomeSettingsCard(
    state: AppState,
    onLocate: () -> Unit,
    onSearchAddresses: suspend (String, Boolean) -> List<AddressMatch>,
    onSaveHomePlace: (GeoPoint, String, Double) -> Boolean,
    onClearHomePlace: () -> Unit,
    onSetTimeRulesOnlyAtHome: (Boolean) -> Unit,
    onNotice: (String) -> Unit
) {
    val home = state.homePlace
    var editing by rememberSaveable { mutableStateOf(false) }
    var label by rememberSaveable(home?.label) { mutableStateOf(home?.label ?: HomePlace.DEFAULT_LABEL) }
    var radiusText by rememberSaveable(home?.radiusMeters) {
        mutableStateOf((home?.radiusMeters?.toInt() ?: HomePlace.DEFAULT_RADIUS_METERS.toInt()).toString())
    }
    var latText by rememberSaveable(home?.point?.latitude) {
        mutableStateOf(home?.point?.latitude?.let { String.format(Locale.US, "%.6f", it) }.orEmpty())
    }
    var lonText by rememberSaveable(home?.point?.longitude) {
        mutableStateOf(home?.point?.longitude?.let { String.format(Locale.US, "%.6f", it) }.orEmpty())
    }
    var showManualCoords by rememberSaveable { mutableStateOf(false) }
    var pendingUseGps by rememberSaveable { mutableStateOf(false) }

    var addressQuery by rememberSaveable { mutableStateOf("") }
    var addressDropdownOpen by remember { mutableStateOf(false) }
    var addressResults by remember { mutableStateOf<List<AddressMatch>>(emptyList()) }
    var addressSearching by remember { mutableStateOf(false) }
    var addressError by remember { mutableStateOf<String?>(null) }
    var addressNonce by remember { mutableStateOf(0) }

    LaunchedEffect(state.location, pendingUseGps) {
        val fix = state.location
        if (pendingUseGps && fix != null) {
            pendingUseGps = false
            latText = String.format(Locale.US, "%.6f", fix.latitude)
            lonText = String.format(Locale.US, "%.6f", fix.longitude)
            if (label.isBlank()) label = HomePlace.DEFAULT_LABEL
        }
    }

    LaunchedEffect(addressQuery, addressDropdownOpen, addressNonce) {
        val normalized = AddressGeocoder.normalizeQuery(addressQuery)
        if (!addressDropdownOpen || normalized.isEmpty()) {
            addressSearching = false
            addressError = null
            if (normalized.isEmpty()) addressResults = emptyList()
            return@LaunchedEffect
        }
        val immediate = addressNonce > 0
        if (!immediate && !AddressGeocoder.shouldAutoSearch(normalized)) {
            addressSearching = false
            return@LaunchedEffect
        }
        if (!immediate) delay(AddressGeocoder.DEBOUNCE_MS)
        addressSearching = true
        addressError = null
        try {
            addressResults = onSearchAddresses(normalized, immediate)
            addressSearching = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            addressSearching = false
            addressError = e.message?.takeIf { it.isNotBlank() } ?: "Address search is unavailable."
        }
    }

    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(43.dp)
                    .background(Palette.primary.copy(alpha = .15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Home, null, tint = Palette.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Home location", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (home != null) {
                        "${home.label} · within ${home.radiusMeters.toInt()} m"
                    } else {
                        "Not set yet · keep time-based triggers at Home"
                    },
                    color = if (home != null) Palette.primary else Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            TextButton(onClick = { editing = !editing }) {
                Text(
                    when {
                        editing -> "Close"
                        home == null -> "Set Home"
                        else -> "Change"
                    },
                    color = Palette.primary
                )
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
                    if (home != null && state.timeRulesOnlyAtHome) Palette.primary.copy(alpha = 0.6f)
                    else Palette.border,
                    RoundedCornerShape(12.dp)
                )
                .clickable {
                    if (home == null) {
                        editing = true
                        onNotice("Set your Home location below first.")
                    } else {
                        onSetTimeRulesOnlyAtHome(!state.timeRulesOnlyAtHome)
                    }
                }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Only run time-based triggers at Home",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (home != null && state.timeRulesOnlyAtHome) Palette.primary else Palette.text
                )
                Text(
                    when {
                        home == null -> "Set Home below so time-window automations only go off when you're there."
                        state.timeRulesOnlyAtHome -> "On · morning & evening time windows only fire within ${home.radiusMeters.toInt()} m of ${home.label}."
                        else -> "Off · time windows can fire anywhere unless a rule is set to Only at Home."
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.secondary
                )
            }
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = home != null && state.timeRulesOnlyAtHome,
                enabled = home != null,
                onCheckedChange = onSetTimeRulesOnlyAtHome
            )
        }

        if (editing) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = addressQuery,
                onValueChange = { text ->
                    addressQuery = text.take(140)
                    addressNonce = 0
                    addressDropdownOpen = text.isNotBlank()
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Search Home address") },
                placeholder = { Text("123 Main St, apartment, or town…") },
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
                            addressResults = emptyList()
                            addressError = null
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = Palette.muted)
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    if (addressQuery.isNotBlank()) {
                        addressDropdownOpen = true
                        addressNonce += 1
                    }
                })
            )

            if (addressDropdownOpen && addressQuery.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                val dropShape = RoundedCornerShape(12.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(dropShape)
                        .background(Palette.elevated)
                        .border(1.dp, Palette.border, dropShape)
                ) {
                    when {
                        addressResults.isNotEmpty() -> {
                            addressResults.forEachIndexed { idx, match ->
                                if (idx > 0) {
                                    HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))
                                }
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            latText = String.format(Locale.US, "%.6f", match.point.latitude)
                                            lonText = String.format(Locale.US, "%.6f", match.point.longitude)
                                            if (label.isBlank() || label == HomePlace.DEFAULT_LABEL) {
                                                label = match.label.ifBlank { HomePlace.DEFAULT_LABEL }
                                            }
                                            addressQuery = ""
                                            addressDropdownOpen = false
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        match.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (match.detail.isNotBlank()) {
                                        Text(
                                            match.detail,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Palette.secondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                        addressError != null -> {
                            Text(
                                addressError.orEmpty(),
                                modifier = Modifier.padding(12.dp),
                                color = Palette.coral,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        addressSearching -> {
                            Text(
                                "Searching OpenStreetMap addresses…",
                                modifier = Modifier.padding(12.dp),
                                color = Palette.secondary,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val chipShape = RoundedCornerShape(50)
                Text(
                    if (state.location != null) "Use current GPS" else "Locate & use GPS",
                    color = Palette.primary,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .clip(chipShape)
                        .background(Palette.primary.copy(alpha = 0.15f))
                        .border(1.dp, Palette.primary.copy(alpha = 0.6f), chipShape)
                        .clickable {
                            val fix = state.location
                            if (fix != null) {
                                latText = String.format(Locale.US, "%.6f", fix.latitude)
                                lonText = String.format(Locale.US, "%.6f", fix.longitude)
                            } else {
                                pendingUseGps = true
                                onLocate()
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
                state.pins
                    .distinctBy { it.place.trim().lowercase(Locale.ROOT) to it.point }
                    .take(4)
                    .forEach { pin ->
                        val pinLabel = pin.place.takeIf {
                            it.isNotBlank() && !it.equals("Somewhere special", ignoreCase = true)
                        } ?: pin.title
                        Text(
                            "Pin: $pinLabel",
                            color = Palette.secondary,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier
                                .clip(chipShape)
                                .background(Palette.elevated)
                                .border(1.dp, Palette.border, chipShape)
                                .clickable {
                                    latText = String.format(Locale.US, "%.6f", pin.point.latitude)
                                    lonText = String.format(Locale.US, "%.6f", pin.point.longitude)
                                    if (label.isBlank()) label = HomePlace.DEFAULT_LABEL
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
            }

            val parsedLat = latText.trim().toDoubleOrNull()
            val parsedLon = lonText.trim().toDoubleOrNull()
            if (parsedLat != null && parsedLon != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    String.format(Locale.US, "Selected coordinates: %.5f, %.5f", parsedLat, parsedLon),
                    color = Palette.primary,
                    style = MaterialTheme.typography.labelMedium
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(80) },
                    modifier = Modifier.weight(1.3f),
                    singleLine = true,
                    label = { Text("Label") },
                    placeholder = { Text("Home") }
                )
                OutlinedTextField(
                    value = radiusText,
                    onValueChange = { radiusText = it.take(4) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Radius (m)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }

            TextButton(onClick = { showManualCoords = !showManualCoords }) {
                Text(
                    if (showManualCoords) "Hide coordinates" else "Enter coordinates manually",
                    color = Palette.lilac
                )
            }
            if (showManualCoords) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("Latitude") }
                    )
                    OutlinedTextField(
                        value = lonText,
                        onValueChange = { lonText = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("Longitude") }
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PrimaryButton(
                    text = "Save Home",
                    onClick = {
                        val lat = latText.trim().toDoubleOrNull()
                        val lon = lonText.trim().toDoubleOrNull()
                        val radius = radiusText.trim().toDoubleOrNull()
                        if (lat == null || lon == null) {
                            onNotice("Search your Home address, tap Use current GPS, or enter coordinates.")
                        } else if (radius == null) {
                            onNotice("Enter a radius between 20 and 2000 meters.")
                        } else if (onSaveHomePlace(GeoPoint(lat, lon), label, radius)) {
                            editing = false
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                if (home != null) {
                    TextButton(onClick = {
                        onClearHomePlace()
                        latText = ""
                        lonText = ""
                        editing = false
                    }) {
                        Text("Clear", color = Palette.coral)
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            "Home coordinates stay strictly on this device in private app settings — never cloud-synced or backed up.",
            color = Palette.muted,
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
private fun PinArrivalSettingsCard(
    state: AppState,
    onSetPinArrivalAlerts: (Boolean) -> Unit,
    onToggleWatch: (Boolean) -> Unit,
    onTogglePinAutoPlay: (String) -> Unit
) {
    var manageOpen by rememberSaveable { mutableStateOf(false) }
    val preApprovedCount = state.pins.count { it.autoPlayOnArrival }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(43.dp)
                    .background(Palette.primary.copy(alpha = .15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.LocationOn, null, tint = Palette.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Pin arrival notifications", style = MaterialTheme.typography.titleLarge)
                Text(
                    when {
                        !state.pinArrivalAlerts -> "Off"
                        preApprovedCount == 0 -> "Ask before playing · 0 pre-approved pins"
                        preApprovedCount == 1 -> "1 pin pre-approved to always play"
                        else -> "$preApprovedCount pins pre-approved to always play"
                    },
                    color = Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Switch(
                checked = state.pinArrivalAlerts,
                onCheckedChange = onSetPinArrivalAlerts
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "When you arrive at a saved pin, Soundtrail sends a push notification asking if you " +
                "want to play that place's playlist. Pre-approved pins skip the question and start " +
                "playing automatically.",
            color = Palette.muted,
            style = MaterialTheme.typography.labelMedium
        )
        if (state.pinArrivalAlerts && !state.watchStatus.running) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Palette.elevated)
                    .border(1.dp, Palette.border, RoundedCornerShape(12.dp))
                    .clickable { onToggleWatch(true) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Background arrival watch is off",
                        style = MaterialTheme.typography.titleSmall,
                        color = Palette.text
                    )
                    Text(
                        "Turn on Arrival watch to detect pins while your phone is in your pocket.",
                        style = MaterialTheme.typography.labelMedium,
                        color = Palette.secondary
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text("Turn on", color = Palette.primary, style = MaterialTheme.typography.titleSmall)
            }
        }
        if (state.pins.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = { manageOpen = !manageOpen }) {
                Text(
                    if (manageOpen) "Hide pin pre-approvals"
                    else "Pre-approve pins (${state.pins.size})",
                    color = Palette.primary
                )
            }
            if (manageOpen) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.pins.forEach { pin ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Palette.elevated)
                                .border(
                                    1.dp,
                                    if (pin.autoPlayOnArrival) Palette.primary.copy(alpha = 0.6f)
                                    else Palette.border,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable { onTogglePinAutoPlay(pin.id) }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    pin.place.ifBlank { pin.title },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Palette.text
                                )
                                Text(
                                    listOfNotNull(
                                        pin.title.takeIf { it.isNotBlank() },
                                        pin.artist.takeIf { it.isNotBlank() }
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Palette.secondary
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (pin.autoPlayOnArrival) "✓ Always play" else "Ask first",
                                color = if (pin.autoPlayOnArrival) Palette.primary else Palette.secondary,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }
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
                    homePlace = state.homePlace,
                    timeRulesOnlyAtHome = state.timeRulesOnlyAtHome,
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
    shareAnonymousAnalytics: Boolean,
    syncEffectiveServer: String,
    onSetShareAnonymousAnalytics: (Boolean) -> Unit,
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
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Share anonymous app usage counts", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Off by default. Sends only coarse feature counters (never songs, places, " +
                        "coordinates, account IDs, or quiz answers) over HTTPS to $syncEffectiveServer.",
                    color = Palette.secondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = shareAnonymousAnalytics,
                onCheckedChange = onSetShareAnonymousAnalytics
            )
        }
    }
}

@Composable
private fun LyricsSettingsCard(
    onlineLyricsEnabled: Boolean,
    onSetOnlineLyricsEnabled: (Boolean) -> Unit
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(43.dp)
                    .background(Palette.lilac.copy(alpha = .16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.MusicNote, null, tint = Palette.lilac)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Synced lyrics", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (onlineLyricsEnabled) "Local tags + LRCLIB over HTTPS"
                    else "Offline embedded audio tags only",
                    color = if (onlineLyricsEnabled) Palette.primary else Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Switch(
                checked = onlineLyricsEnabled,
                onCheckedChange = onSetOnlineLyricsEnabled
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Embedded lyrics inside attached or downloaded audio files always work offline with " +
                "no network traffic. Turning this on fetches time-synced .lrc lines over HTTPS " +
                "from LRCLIB (free, MIT-licensed open database, no account or API key) when you " +
                "open the Lyrics tab in the expanded player.",
            color = Palette.muted,
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
private fun AppUpdateSettingsCard(
    update: AppUpdateUiState,
    actions: AppUpdateActions
) {
    val storeManaged = update.storeInstallerLabel != null
    val busy = update.phase == AppUpdatePhase.CHECKING ||
        update.phase == AppUpdatePhase.DOWNLOADING ||
        update.phase == AppUpdatePhase.VERIFYING ||
        update.phase == AppUpdatePhase.INSTALLING

    val signerLabel = when (update.installedSignerKind) {
        SignerTrustKind.PRODUCTION_RELEASE -> "Verified Release Key"
        SignerTrustKind.SHARED_DEBUG -> "Shared Debug Key"
        SignerTrustKind.STORE_OR_CUSTOM -> "${update.storeInstallerLabel ?: "Store"} Signing Key"
        SignerTrustKind.UNKNOWN -> "Local Build"
    }
    val shortInstalledFp = AppUpdatePolicy.formatShortFingerprint(update.installedSignerSha256)

    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(43.dp)
                    .background(Palette.primary.copy(alpha = .15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.SystemUpdate, null, tint = Palette.primary)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("App updates & verification", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Installed: v${update.installedVersionName.ifBlank { "1.2.1" }} " +
                        "(build ${update.installedVersionCode}) · $signerLabel",
                    color = Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (update.installedSignerSha256.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Verified,
                    contentDescription = null,
                    tint = if (update.installedSignerKind == SignerTrustKind.PRODUCTION_RELEASE) {
                        Palette.primary
                    } else {
                        Palette.lilac
                    },
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    "Signer X.509 SHA-256: $shortInstalledFp",
                    color = Palette.muted,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        if (storeManaged) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Installed through ${update.storeInstallerLabel}. Automatic updates stay off here " +
                    "so ${update.storeInstallerLabel} keeps managing updates signed with its key.",
                color = Palette.secondary,
                style = MaterialTheme.typography.labelMedium
            )
        }

        if (!update.statusMessage.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                update.statusMessage,
                color = if (update.phase == AppUpdatePhase.VERIFIED_READY) Palette.primary else Palette.text,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        if (!update.error.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                update.error,
                color = Palette.coral,
                style = MaterialTheme.typography.labelMedium
            )
        }

        if (update.phase == AppUpdatePhase.DOWNLOADING || update.phase == AppUpdatePhase.VERIFYING) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { (update.downloadPercent.coerceIn(0, 100)) / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = Palette.primary,
                trackColor = Palette.elevated
            )
        }

        val candidate = update.available
        if (candidate != null) {
            Spacer(Modifier.height(10.dp))
            val boxShape = RoundedCornerShape(12.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(boxShape)
                    .background(Palette.elevated)
                    .border(1.dp, Palette.border, boxShape)
                    .padding(12.dp)
            ) {
                Text(
                    "Soundtrail ${candidate.versionName}" +
                        (candidate.versionCode?.let { " (build $it)" }.orEmpty()),
                    style = MaterialTheme.typography.titleMedium,
                    color = Palette.text
                )
                if (candidate.releaseNotes.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        candidate.releaseNotes,
                        style = MaterialTheme.typography.labelMedium,
                        color = Palette.secondary,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (update.verifiedSha256 != null && update.verifiedSignerSha256 != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "✓ APK SHA-256 ${AppUpdatePolicy.formatShortFingerprint(update.verifiedSha256)} · " +
                            "Signer ${AppUpdatePolicy.formatShortFingerprint(update.verifiedSignerSha256)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Palette.primary
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (update.phase) {
                AppUpdatePhase.UPDATE_AVAILABLE -> {
                    PrimaryButton(
                        "Download & verify",
                        actions.onDownloadAndVerify,
                        Modifier.weight(1f)
                    )
                    TextButton(onClick = actions.onCheckForUpdates) {
                        Text("Recheck", color = Palette.secondary)
                    }
                }
                AppUpdatePhase.VERIFIED_READY -> {
                    if (update.certificateCheck != CertificateCheck.UPGRADE_FROM_DEBUG_TO_RELEASE) {
                        PrimaryButton(
                            "Install verified update",
                            actions.onInstallVerified,
                            Modifier.weight(1f)
                        )
                    }
                    TextButton(onClick = actions.onCheckForUpdates) {
                        Text("Recheck", color = Palette.secondary)
                    }
                }
                else -> {
                    PrimaryButton(
                        if (busy) "Working…" else "Check for updates",
                        actions.onCheckForUpdates,
                        Modifier.fillMaxWidth(),
                        enabled = !busy
                    )
                }
            }
        }

        if (!storeManaged) {
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-check for updates", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Checks GitHub Releases over HTTPS at most every 12 hours.",
                        color = Palette.secondary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Switch(
                    checked = update.autoCheckEnabled,
                    onCheckedChange = actions.onSetAutoCheck
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-download & verify updates", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Stages new releases after verifying SHA-256, versionCode, and X.509 signer.",
                        color = Palette.secondary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Switch(
                    checked = update.autoDownloadEnabled,
                    onCheckedChange = actions.onSetAutoDownload
                )
            }
        }
    }
}
