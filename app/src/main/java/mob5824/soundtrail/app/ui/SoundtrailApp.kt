package mob5824.soundtrail.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import mob5824.soundtrail.app.AppState
import mob5824.soundtrail.app.PinInput
import mob5824.soundtrail.app.automation.PinArrivalDecision
import mob5824.soundtrail.app.update.AppUpdatePhase
import mob5824.soundtrail.app.update.CertificateCheck
import mob5824.soundtrail.app.voice.CarWakePhase
import mob5824.soundtrail.app.voice.CarWakeStatus
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.data.ListeningRecap
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.data.ReleaseNotesEntry
import mob5824.soundtrail.app.data.SoundTrailLogic
import mob5824.soundtrail.app.data.TrailLeg
import mob5824.soundtrail.app.integrations.AddressMatch
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.integrations.JellyfinCollection
import mob5824.soundtrail.app.integrations.MusicSearchFilter
import mob5824.soundtrail.app.integrations.TrackResult
import mob5824.soundtrail.app.taste.TasteAnswers
import mob5824.soundtrail.app.taste.TasteQuiz
import mob5824.soundtrail.app.integrations.YouTubeMusicCollection
import mob5824.soundtrail.app.integrations.YouTubeMusicPlaylistScope
import mob5824.soundtrail.app.playback.NowPlaying
import mob5824.soundtrail.app.playback.SleepTimerState
import java.io.Serializable
import java.util.Locale

internal data class PinDraft(
    val nonce: Long = System.nanoTime(),
    val editPinId: String? = null,
    val title: String = "",
    val artist: String = "",
    val place: String = "",
    val note: String = "",
    val url: String = "",
    /** Set when the pin was started from a long-press on the map; prefills the editor. */
    val lat: Double? = null,
    val lon: Double? = null,
    /** True when opened by long-pressing or picking a spot directly on the map. */
    val fromMap: Boolean = false,
    val autoPlayOnArrival: Boolean = false,
    val iconKey: String = "default"
) : Serializable {
    companion object { private const val serialVersionUID = 1L }
}

private enum class Tab(val label: String) {
    HOME("Explore"), SEARCH("Search"), ASK("Ask"), PINS("Pins"), LISTS("Lists")
}

private data class PinWithDistance(val pin: MusicPin, val distanceMeters: Double?)

/** Calculate each distance once; screens remember the result until pins or location change. */
private fun orderPins(pins: List<MusicPin>, location: GeoPoint?): List<PinWithDistance> {
    val withDistance = pins.map { pin ->
        PinWithDistance(pin, location?.distanceTo(pin.point))
    }
    return if (location == null) withDistance else {
        withDistance.sortedBy { it.distanceMeters ?: Double.POSITIVE_INFINITY }
    }
}

internal data class TrailActions(
    val onCreateTrail: (name: String, note: String, pinIds: List<String>, legs: List<TrailLeg>) -> Boolean,
    val onDeleteTrail: (String) -> Unit,
    val onSelectTrail: (String?) -> Unit,
    val onPlayTrail: (String) -> Unit,
    val onPlayTrailReversed: (String) -> Unit = {},
    val onPlayLegPlaylist: (String) -> Unit = {},
    val onPlayTrailLeg: (trailId: String, playlistId: String) -> Unit = { _, plId -> onPlayLegPlaylist(plId) },
    val onSetBetweenPinsPlaylist: (fromPinId: String, toPinId: String, playlistId: String) -> Unit = { _, _, _ -> },
    val onToggleWalkMode: (String) -> Unit
)

internal data class SleepTimerActions(
    val state: StateFlow<SleepTimerState>,
    val onSelectMinutes: (Int) -> Unit,
    val onEndOfTrack: () -> Unit,
    val onCancel: () -> Unit
)

internal data class InsightsActions(
    val buildRecap: () -> ListeningRecap,
    val onClearPlayHistory: () -> Unit,
    val onSetShareAnonymousAnalytics: (Boolean) -> Unit = {}
)

@Composable
internal fun SoundtrailApp(
    state: AppState,
    messages: Flow<String>,
    incomingDraft: PinDraft?,
    onIncomingConsumed: () -> Unit,
    openListsSignal: Int,
    nowPlaying: StateFlow<NowPlaying?>,
    lists: ListsActions,
    assistant: AssistantActions,
    trails: TrailActions,
    sleepTimer: SleepTimerActions,
    playerSheet: PlayerSheetActions,
    insights: InsightsActions,
    onLocate: () -> Unit,
    onSearch: (String) -> Unit,
    onSelectSearchProvider: (MusicProvider) -> Unit,
    onConnectJellyfin: (String, String, String) -> Unit,
    onDisconnectJellyfin: () -> Unit,
    onOpenJellyfin: () -> Unit,
    backupBusy: Boolean,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    managedBackups: ManagedBackupControls,
    onCreateCloudSyncAccount: (server: String, email: String, password: String) -> Unit,
    onSignInCloudSync: (server: String, email: String, password: String) -> Unit,
    onUnlockCloudSync: (String) -> Unit,
    onSyncCloudData: () -> Unit,
    /** The activity gates this on the device's own unlock before the view model is asked. */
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
    onSetListenBrainzNowPlaying: (Boolean) -> Unit = {},
    onSaveListenBrainzToken: (String) -> Unit,
    onClearListenBrainzPending: () -> Unit = {},
    onDisconnectListenBrainz: () -> Unit,
    onSetShowAlbumCovers: (Boolean) -> Unit = {},
    onSetChristmasTheme: (Boolean) -> Unit = {},
    onSetAppTheme: (AppTheme) -> Unit = {},
    onSetChristmasSnowfall: (Boolean) -> Unit = {},
    onAnswerChristmasPrompt: (Boolean) -> Unit = {},
    onDismissFirstInstallSetup: () -> Unit = {},
    onSetHomeHere: () -> Unit = {},
    missingPermissionsCount: Int = 0,
    onRequestAllPermissions: () -> Unit = {},
    batteryUnrestricted: Boolean = false,
    onOpenBatterySettings: () -> Unit = {},
    onDismissReleaseNotes: () -> Unit = {},
    onOpenReleaseNotes: () -> Unit = {},
    onSharePassportLink: (String) -> Unit = {},
    onSharePassportFile: (String) -> Unit = {},
    onImportPassportText: (String) -> Unit = {},
    onPickPassportFile: () -> Unit = {},
    onSetYouTubePreferredClient: (String) -> Unit = {},
    onSetPinArrivalAlerts: (Boolean) -> Unit = {},
    onTogglePinAutoPlay: (String) -> Unit = {},
    onAnswerArrivalPrompt: (play: Boolean, alwaysApprove: Boolean) -> Unit = { _, _ -> },
    onSaveHomePlace: (GeoPoint, String, Double) -> Boolean = { _, _, _ -> false },
    onClearHomePlace: () -> Unit = {},
    onSetTimeRulesOnlyAtHome: (Boolean) -> Unit = {},
    onTogglePlayback: () -> Unit,
    onStopPlayback: () -> Unit,
    onPlay: (MusicPin) -> Unit,
    onPlayPinGroup: (List<MusicPin>) -> Unit = { group -> group.firstOrNull()?.let(onPlay) },
    onMap: (GeoPoint) -> Unit,
    onDelete: (String) -> Unit,
    /** Starts a search result in the app's one player; every result is a song on the listener's server. */
    onPlayTrack: (TrackResult) -> Unit,
    onQueueTrack: (TrackResult) -> Unit = {},
    onSavePin: (PinInput) -> Boolean,
    onSearchYouTubeMusic: suspend (String) -> List<TrackResult>,
    onSearchYouTubeAlbums: suspend (String) -> List<mob5824.soundtrail.app.integrations.YouTubeMusicCollection> = { emptyList() },
    onSearchYouTubePinPlaylists: suspend (String) -> List<mob5824.soundtrail.app.integrations.YouTubeMusicCollection> = { emptyList() },
    onLoadYouTubeAlbumTracks: suspend (mob5824.soundtrail.app.integrations.YouTubeMusicCollection) -> List<TrackResult> = { emptyList() },
    onLoadYouTubePlaylistTracks: suspend (mob5824.soundtrail.app.integrations.YouTubeMusicCollection) -> List<TrackResult> = { emptyList() },
    onSearchAddresses: suspend (String, Boolean) -> List<AddressMatch>,
    onNotice: (String) -> Unit,
    onPlaylistQueryChange: (String) -> Unit = {},
    onSelectPlaylistScope: (YouTubeMusicPlaylistScope) -> Unit = {},
    onSearchPlaylists: (String) -> Unit,
    onPlayCommunityPlaylist: (YouTubeMusicCollection, Int) -> Unit = { _, _ -> },
    onOpenPlaylistPreview: (YouTubeMusicCollection) -> Unit = {},
    onClosePlaylistPreview: () -> Unit = {},
    onImportPlaylist: (YouTubeMusicCollection, String, String?) -> Unit,
    onClearPlaylistSearch: () -> Unit,
    onSelectFilter: (MusicSearchFilter) -> Unit,
    onOpenCollection: (JellyfinCollection) -> Unit,
    onOpenTasteQuiz: () -> Unit,
    onClearTasteQuiz: () -> Unit,
    onDismissTasteQuiz: () -> Unit,
    onSaveTasteQuiz: (TasteAnswers) -> Unit,
    appUpdateActions: AppUpdateActions = AppUpdateActions()
) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    // Keep an unfinished pin editor intact across rotation and process recreation.
    var draft by rememberSaveable { mutableStateOf<PinDraft?>(null) }
    var showTrailCreator by rememberSaveable { mutableStateOf(false) }
    var showInsights by rememberSaveable { mutableStateOf(false) }
    var showPassport by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showPlayerSheet by rememberSaveable { mutableStateOf(false) }
    var settingsSection by rememberSaveable { mutableStateOf(SettingsSection.ALL) }
    var showSleepTimer by rememberSaveable { mutableStateOf(false) }
    var shareTarget by remember { mutableStateOf<ShareTarget?>(null) }
    fun openEditPin(pin: MusicPin) {
        draft = PinDraft(
            editPinId = pin.id,
            title = pin.title,
            artist = pin.artist,
            place = pin.place,
            note = pin.note,
            url = pin.url,
            lat = pin.point.latitude,
            lon = pin.point.longitude,
            autoPlayOnArrival = pin.autoPlayOnArrival,
            iconKey = pin.icon.key
        )
    }
    fun openSettingsAt(target: SettingsSection = SettingsSection.ALL) {
        settingsSection = target
        showSettings = true
    }
    var insightsVersion by remember { mutableStateOf(0) }
    var pendingDelete by remember { mutableStateOf<MusicPin?>(null) }
    var pendingSavePlaylist by remember { mutableStateOf<Pair<YouTubeMusicCollection, String?>?>(null) }
    val communityPlaylistActions = remember(
        onPlaylistQueryChange,
        onSelectPlaylistScope,
        onSearchPlaylists,
        onClearPlaylistSearch,
        onPlayCommunityPlaylist,
        onOpenPlaylistPreview,
        onClosePlaylistPreview,
        onImportPlaylist
    ) {
        CommunityPlaylistActions(
            onQueryChange = onPlaylistQueryChange,
            onSelectScope = onSelectPlaylistScope,
            onSearch = onSearchPlaylists,
            onClear = onClearPlaylistSearch,
            onPlay = onPlayCommunityPlaylist,
            onOpenPreview = onOpenPlaylistPreview,
            onClosePreview = onClosePlaylistPreview,
            onImport = onImportPlaylist,
            onPinTrack = { track ->
                draft = PinDraft(title = track.title, artist = track.artist, url = track.url)
            }
        )
    }
    val snackbars = remember { SnackbarHostState() }
    LaunchedEffect(messages) { messages.collectLatest { snackbars.showSnackbar(it) } }
    LaunchedEffect(incomingDraft?.nonce) {
        if (incomingDraft != null) {
            showSettings = false
            draft = incomingDraft
            onIncomingConsumed()
        }
    }
    LaunchedEffect(openListsSignal) {
        if (openListsSignal > 0) {
            showSettings = false
            tab = Tab.LISTS
        }
    }
    BackHandler(showPlayerSheet) { showPlayerSheet = false }
    BackHandler(showSettings) { showSettings = false }
    BackHandler(draft != null) { draft = null }
    BackHandler(showTrailCreator) { showTrailCreator = false }
    BackHandler(showInsights) { showInsights = false }

    if (showSleepTimer) {
        val timerState by sleepTimer.state.collectAsState()
        SleepTimerDialog(
            state = timerState,
            onSelectMinutes = sleepTimer.onSelectMinutes,
            onEndOfTrack = sleepTimer.onEndOfTrack,
            onCancelTimer = sleepTimer.onCancel,
            onDismiss = { showSleepTimer = false }
        )
    }

    pendingDelete?.let { pin ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove this pin?") },
            text = { Text("${pin.title} will be removed from this device. Your music account is not affected.") },
            confirmButton = {
                TextButton(onClick = { onDelete(pin.id); pendingDelete = null }) {
                    Text("Remove", color = Palette.coral)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Keep it") }
            },
            containerColor = Palette.elevated
        )
    }

    state.arrivalPrompt?.let { prompt ->
        ArrivalPromptDialog(
            decision = prompt,
            onPlayOnce = { onAnswerArrivalPrompt(true, false) },
            onAlwaysPlay = { onAnswerArrivalPrompt(true, true) },
            onDismiss = { onAnswerArrivalPrompt(false, false) }
        )
    }

    state.releaseNotes?.let { notes ->
        ReleaseNotesDialog(
            notes = notes,
            history = state.releaseNotesHistory,
            onDismiss = onDismissReleaseNotes
        )
    }

    if (state.releaseNotes == null && state.showFirstInstallSetup) {
        FirstInstallSetupDialog(
            state = state,
            micAvailable = assistant.micAvailable,
            missingPermissionsCount = missingPermissionsCount,
            onRequestAllPermissions = onRequestAllPermissions,
            batteryUnrestricted = batteryUnrestricted,
            onOpenBatterySettings = onOpenBatterySettings,
            onSetHomeHere = onSetHomeHere,
            onToggleWatch = lists.onToggleWatch,
            onToggleCarWakeWord = assistant.onToggleCarWakeWord,
            onOpenHomeSettings = {
                onDismissFirstInstallSetup()
                openSettingsAt(SettingsSection.VOICE_PLACES)
            },
            onDismiss = onDismissFirstInstallSetup
        )
    }

    if (state.releaseNotes == null && !state.showFirstInstallSetup && state.showChristmasPrompt) {
        ChristmasThemePromptDialog(
            onTurnOn = { onAnswerChristmasPrompt(true) },
            onDismiss = { onAnswerChristmasPrompt(false) }
        )
    }

    if (showPassport) {
        PassportDialog(
            state = state,
            onSharePassportLink = onSharePassportLink,
            onSharePassportFile = onSharePassportFile,
            onImportPassportText = onImportPassportText,
            onPickPassportFile = onPickPassportFile,
            onNotice = onNotice,
            onDismiss = { showPassport = false }
        )
    }

    shareTarget?.let { target ->
        ShareCardDialog(
            target = target,
            onSharePostcard = {
                if (!PostcardExporter.sharePostcardImage(context, target)) {
                    onNotice("Couldn't share that postcard image on this device.")
                }
            },
            onSharePortableCard = {
                if (!PostcardExporter.sharePortableJson(context, target, state.pins)) {
                    onNotice("Couldn't share that .soundtrail card on this device.")
                }
            },
            onDismiss = { shareTarget = null }
        )
    }

    if (state.previewPlaylist != null) {
        CommunityPlaylistPreviewDialog(
            state = state,
            actions = communityPlaylistActions,
            onRequestSave = { collection -> pendingSavePlaylist = collection to null }
        )
    }

    pendingSavePlaylist?.let { (collection, targetPlaylistId) ->
        UseCommunityPlaylistDialog(
            collection = collection,
            state = state,
            defaultTargetPlaylistId = targetPlaylistId,
            onConfirm = { place, chosenTargetId ->
                onImportPlaylist(collection, place, chosenTargetId)
                pendingSavePlaylist = null
            },
            onDismiss = { pendingSavePlaylist = null }
        )
    }

    val openSettingsAction: (() -> Unit)? =
        if (showSettings || state.taste.open) null else ({ openSettingsAt(SettingsSection.ALL) })
    CompositionLocalProvider(
        LocalShowAlbumCovers provides state.showAlbumCovers,
        LocalOpenSettings provides openSettingsAction
    ) {
    Scaffold(
        containerColor = Palette.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            SnackbarHost(snackbars) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = Palette.elevated,
                    contentColor = Palette.text,
                    actionColor = Palette.primary,
                    dismissActionContentColor = Palette.secondary
                )
            }
        },
        bottomBar = {
            if (!showPlayerSheet) {
                Column {
                    if (state.appUpdate.phase == AppUpdatePhase.VERIFIED_READY &&
                        state.appUpdate.available != null &&
                        !showSettings
                    ) {
                        VerifiedUpdateReadyDock(
                            versionName = state.appUpdate.available.versionName,
                            canInstallInPlace = state.appUpdate.certificateCheck !=
                                CertificateCheck.UPGRADE_FROM_DEBUG_TO_RELEASE,
                            onInstall = appUpdateActions.onInstallVerified,
                            onOpenUpdateSettings = { openSettingsAt(SettingsSection.SYNC_DATA) }
                        )
                    }
                    if (state.carWakeStatus.active) {
                        CarPlayWakeDock(
                            status = state.carWakeStatus,
                            onOpenAsk = {
                                showSettings = false
                                showInsights = false
                                showTrailCreator = false
                                draft = null
                                tab = Tab.ASK
                            },
                            onPauseResume = assistant.onPauseResumeCarWakeWord,
                            onTurnOff = { assistant.onToggleCarWakeWord(false) }
                        )
                    }
                    NowPlayingDock(
                        state = nowPlaying,
                        sleepTimer = sleepTimer.state,
                        onToggle = onTogglePlayback,
                        onStop = onStopPlayback,
                        onSkipNext = playerSheet.onSkipNext,
                        onExpand = { showPlayerSheet = true },
                        onOpenSleepTimer = { showSleepTimer = true }
                    )
                    if (draft == null && !showTrailCreator && !showInsights && !showSettings) {
                        BottomTabs(tab) { tab = it }
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            // The quiz opened from the Mood tab covers the tabs rather than sitting inside one:
            // it is a short, self-contained flow, and answering it should not be interrupted by
            // tapping to another tab halfway through.
            if (state.taste.open) {
                val libraryArtists = remember(state.pins, state.playlists) {
                    (state.pins.map { it.artist } +
                        state.playlists.flatMap { list -> list.items.map { it.artist } })
                        .filter { it.isNotBlank() }
                }
                BackHandler { onDismissTasteQuiz() }
                TasteQuizScreen(
                    // Re-open with what was already given, so editing is editing.
                    initial = state.taste.answers,
                    entry = false,
                    onSave = onSaveTasteQuiz,
                    onDismiss = onDismissTasteQuiz,
                    onClear = onClearTasteQuiz,
                    alreadyAnswered = state.taste.completed,
                    libraryArtists = libraryArtists
                )
                return@Box
            }
            val editor = draft
            if (showPlayerSheet) {
                NowPlayingSheet(
                    nowPlayingFlow = nowPlaying,
                    sleepTimerFlow = sleepTimer.state,
                    playlists = state.playlists,
                    actions = playerSheet.copy(
                        onOpenSleepTimer = { showSleepTimer = true }
                    ),
                    onClose = { showPlayerSheet = false }
                )
            } else if (editor != null) {
                PinEditor(
                    draft = editor,
                    currentLocation = state.location,
                    locating = state.locating,
                    onBack = { draft = null },
                    onLocate = onLocate,
                    onSearchYouTubeMusic = onSearchYouTubeMusic,
                    onSearchYouTubeAlbums = onSearchYouTubeAlbums,
                    onSearchYouTubePlaylists = onSearchYouTubePinPlaylists,
                    onLoadYouTubeAlbumTracks = onLoadYouTubeAlbumTracks,
                    onLoadYouTubePlaylistTracks = onLoadYouTubePlaylistTracks,
                    onSearchAddresses = onSearchAddresses,
                    onSave = { input ->
                        if (onSavePin(input)) { draft = null; tab = Tab.PINS; true } else false
                    }
                )
            } else if (showTrailCreator) {
                TrailCreatorScreen(
                    pins = state.pins,
                    playlists = state.playlists,
                    onBack = { showTrailCreator = false },
                    onSave = trails.onCreateTrail
                )
            } else if (showInsights) {
                val recap = remember(state.pins, state.playlists, state.trails, insightsVersion) {
                    insights.buildRecap()
                }
                InsightsScreen(
                    recap = recap,
                    onBack = { showInsights = false },
                    onClearPlayHistory = {
                        insights.onClearPlayHistory()
                        insightsVersion += 1
                    }
                )
            } else if (showSettings) {
                SettingsScreen(
                    state = state,
                    lists = lists,
                    assistant = assistant,
                    onOpenTasteQuiz = onOpenTasteQuiz,
                    onClearTasteQuiz = onClearTasteQuiz,
                    sleepTimer = sleepTimer,
                    insights = insights,
                    initialSection = settingsSection,
                    onBack = { showSettings = false },
                    onLocate = onLocate,
                    onSelectSearchProvider = onSelectSearchProvider,
                    onOpenYouTubeMusicSearch = {
                        onSelectSearchProvider(MusicProvider.YOUTUBE_MUSIC)
                        showSettings = false
                        tab = Tab.SEARCH
                    },
                    onSetYouTubePreferredClient = onSetYouTubePreferredClient,
                    onConnectJellyfin = onConnectJellyfin,
                    onDisconnectJellyfin = onDisconnectJellyfin,
                    onOpenJellyfin = onOpenJellyfin,
                    onOpenInsights = {
                        insightsVersion += 1
                        showInsights = true
                    },
                    backupBusy = backupBusy,
                    onExportBackup = onExportBackup,
                    onImportBackup = onImportBackup,
                    managedBackups = managedBackups,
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
                    onDeleteCloudSyncAccount = onDeleteCloudSyncAccount,
                    onSetListenBrainzEnabled = onSetListenBrainzEnabled,
                    onSetListenBrainzNowPlaying = onSetListenBrainzNowPlaying,
                    onSaveListenBrainzToken = onSaveListenBrainzToken,
                    onClearListenBrainzPending = onClearListenBrainzPending,
                    onDisconnectListenBrainz = onDisconnectListenBrainz,
                    onSetShowAlbumCovers = onSetShowAlbumCovers,
                    onSetChristmasTheme = onSetChristmasTheme,
                    onSetAppTheme = onSetAppTheme,
                    onSetChristmasSnowfall = onSetChristmasSnowfall,
                    onOpenReleaseNotes = onOpenReleaseNotes,
                    batteryUnrestricted = batteryUnrestricted,
                    onOpenBatterySettings = onOpenBatterySettings,
                    onSetPinArrivalAlerts = onSetPinArrivalAlerts,
                    onTogglePinAutoPlay = onTogglePinAutoPlay,
                    onSaveHomePlace = onSaveHomePlace,
                    onClearHomePlace = onClearHomePlace,
                    onSetTimeRulesOnlyAtHome = onSetTimeRulesOnlyAtHome,
                    onSearchAddresses = onSearchAddresses,
                    appUpdateActions = appUpdateActions,
                    onNotice = onNotice
                )
            } else when (tab) {
                Tab.HOME -> HomeScreen(
                    state, onNewPin = { draft = PinDraft() }, onLocate = onLocate,
                    onSeePins = { tab = Tab.PINS },
                    onPlay = onPlay, onMap = onMap, onDelete = { pendingDelete = it },
                    onToggleAutoPlay = { onTogglePinAutoPlay(it.id) },
                    onEditPin = ::openEditPin,
                    onSharePin = { shareTarget = ShareTarget.PinTarget(it) }
                )
                Tab.SEARCH -> MusicSearchScreen(
                    state, onSearch,
                    onConnect = { openSettingsAt(SettingsSection.SOURCES) },
                    onSelectTrack = { draft = PinDraft(title = it.title, artist = it.artist, url = it.url) },
                    onPlayTrack = onPlayTrack,
                    onQueueTrack = onQueueTrack,
                    communityPlaylists = communityPlaylistActions,
                    onRequestSavePlaylist = { collection ->
                        pendingSavePlaylist = collection to null
                    },
                    onSelectProvider = onSelectSearchProvider,
                    onSelectFilter = onSelectFilter,
                    onOpenCollection = onOpenCollection
                )
                Tab.PINS -> PinsScreen(
                    state, onLocate = onLocate,
                    onNewPin = { draft = PinDraft() },
                    onPlay = onPlay,
                    onPlayPinGroup = onPlayPinGroup,
                    onMap = onMap, onDelete = { pendingDelete = it },
                    onToggleAutoPlay = { onTogglePinAutoPlay(it.id) },
                    onEditPin = ::openEditPin,
                    onSharePin = { shareTarget = ShareTarget.PinTarget(it) },
                    onShareTrail = { trail, stops ->
                        shareTarget = ShareTarget.TrailTarget(trail, stops)
                    },
                    onImportShareCard = onImportBackup,
                    onToggleWatch = lists.onToggleWatch,
                    onSaveRule = lists.onSaveRule,
                    onDeleteRule = lists.onDeleteRule,
                    onPlayPlaylist = lists.onPlayPlaylist,
                    onNotice = onNotice,
                    onDropPin = { point ->
                        draft = PinDraft(lat = point.latitude, lon = point.longitude, fromMap = true)
                    },
                    onDropPinAtNamedPlace = { point, placeName ->
                        draft = PinDraft(place = placeName, lat = point.latitude, lon = point.longitude, fromMap = true)
                    },
                    trails = trails,
                    onNewTrail = { showTrailCreator = true },
                    onOpenInsights = {
                        insightsVersion += 1
                        showInsights = true
                    },
                    onOpenPassport = { showPassport = true }
                )
                Tab.ASK -> AssistantScreen(
                    state,
                    assistant,
                    onNotice
                )
                Tab.LISTS -> ListsScreen(
                    state = state,
                    actions = lists,
                    communityPlaylists = communityPlaylistActions,
                    onRequestSavePlaylist = { collection, targetPlaylistId ->
                        pendingSavePlaylist = collection to targetPlaylistId
                    },
                    onNotice = onNotice,
                    onOpenSettings = { openSettingsAt(SettingsSection.VOICE_PLACES) }
                )
            }
        }
    }
    }
}

/** Keep frequent player-progress updates scoped to this small bottom-bar subtree. */
@Composable
private fun NowPlayingDock(
    state: StateFlow<NowPlaying?>,
    sleepTimer: StateFlow<SleepTimerState>,
    onToggle: () -> Unit,
    onStop: () -> Unit,
    onSkipNext: () -> Unit,
    onExpand: () -> Unit,
    onOpenSleepTimer: () -> Unit
) {
    val current by state.collectAsState()
    val timer by sleepTimer.collectAsState()
    current?.let {
        NowPlayingBar(
            nowPlaying = it,
            onToggle = onToggle,
            onStop = onStop,
            sleepTimer = timer,
            onOpenSleepTimer = onOpenSleepTimer,
            onSkipNext = onSkipNext,
            onExpand = onExpand
        )
    }
}

@Composable
private fun BottomTabs(selected: Tab, onSelect: (Tab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Palette.background).navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Tab.entries.forEach { tab ->
            val selectedTab = tab == selected
            val icon = when (tab) {
                Tab.HOME -> Icons.Rounded.Home
                Tab.SEARCH -> Icons.Rounded.Search
                Tab.ASK -> Icons.Rounded.Mic
                Tab.PINS -> Icons.Rounded.Bookmark
                Tab.LISTS -> Icons.Rounded.QueueMusic
            }
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                    .background(if (selectedTab) Palette.elevated else Color.Transparent)
                    .clickable { onSelect(tab) }.padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icon, contentDescription = tab.label,
                    tint = if (selectedTab) Palette.primary else Palette.secondary,
                    modifier = Modifier.size(23.dp))
                Spacer(Modifier.height(3.dp))
                Text(tab.label, color = if (selectedTab) Palette.text else Palette.secondary,
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun HomeScreen(
    state: AppState,
    onNewPin: () -> Unit,
    onLocate: () -> Unit,
    onSeePins: () -> Unit,
    onPlay: (MusicPin) -> Unit,
    onMap: (GeoPoint) -> Unit,
    onDelete: (MusicPin) -> Unit,
    onToggleAutoPlay: (MusicPin) -> Unit,
    onEditPin: (MusicPin) -> Unit,
    onSharePin: (MusicPin) -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(18.dp))
        BrandHeader()
        Spacer(Modifier.height(20.dp))
        HomeHero(onNewPin)
        Spacer(Modifier.height(14.dp))
        LocationBanner(state.location, state.locating, onLocate)
        Spacer(Modifier.height(20.dp))
        SectionHeading(
            title = if (state.location != null && state.pins.isNotEmpty()) "Around you" else "Your soundspots",
            action = if (state.pins.isNotEmpty()) "View all" else null,
            onAction = if (state.pins.isNotEmpty()) onSeePins else null
        )
        Spacer(Modifier.height(10.dp))
        val nearby = remember(state.pins, state.location) {
            orderPins(state.pins, state.location)
        }
        if (nearby.isEmpty()) {
            SurfaceCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LocationOn, null, tint = Palette.primary,
                        modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("No soundspots yet", style = MaterialTheme.typography.titleMedium)
                        Text("Add a song to start your collection.",
                            style = MaterialTheme.typography.bodyMedium, color = Palette.secondary)
                    }
                }
            }
        } else {
            nearby.take(2).forEach { nearbyPin ->
                val pin = nearbyPin.pin
                PinCard(
                    pin,
                    nearbyPin.distanceMeters,
                    onPlay = { onPlay(pin) },
                    onMap = { onMap(pin.point) },
                    onDelete = { onDelete(pin) },
                    onToggleAutoPlay = { onToggleAutoPlay(pin) },
                    onEdit = { onEditPin(pin) },
                    onShare = { onSharePin(pin) }
                )
                Spacer(Modifier.height(10.dp))
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun HomeHero(onNewPin: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(280.dp).clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF344238), Color(0xFF242D29), Color(0xFF20252C))))
    ) {
        Canvas(Modifier.matchParentSize()) {
            val center = Offset(size.width * .88f, size.height * .36f)
            for (radius in listOf(.17f, .31f, .45f)) {
                drawCircle(Palette.primary.copy(alpha = .16f), radius = size.width * radius,
                    center = center, style = Stroke(width = 1.dp.toPx()))
            }
            drawCircle(Palette.primary.copy(alpha = .35f), radius = 6.dp.toPx(),
                center = Offset(size.width * .73f, size.height * .18f))
            drawCircle(Palette.coral.copy(alpha = .7f), radius = 4.dp.toPx(),
                center = Offset(size.width * .66f, size.height * .71f))
            drawCircle(Palette.primary.copy(alpha = .75f), radius = 3.dp.toPx(),
                center = Offset(size.width * .95f, size.height * .78f))
        }
        Column(Modifier.fillMaxSize().padding(23.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Eyebrow("MUSIC, TIED TO PLACE")
            Column {
                Text("Every place\nhas a song.", style = MaterialTheme.typography.displayLarge,
                    color = Palette.text)
                Spacer(Modifier.height(8.dp))
                Text("Save a song to remember the moment.",
                    style = MaterialTheme.typography.bodyMedium, color = Color(0xFFD2DCCE))
            }
            PrimaryButton("Add a soundspot  ↗", onNewPin)
        }
    }
}

@Composable
private fun LocationBanner(point: GeoPoint?, locating: Boolean, onLocate: () -> Unit) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).background(Palette.primaryDark, CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MyLocation, null, tint = Palette.primary, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (point == null) "Find your location" else "You’re here",
                    style = MaterialTheme.typography.titleMedium)
                Text(if (point == null) "Only used when you ask" else
                    String.format(Locale.getDefault(), "%.4f, %.4f", point.latitude, point.longitude),
                    style = MaterialTheme.typography.bodyMedium, color = Palette.secondary)
            }
            TextButton(onClick = onLocate, enabled = !locating) {
                if (locating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(if (point == null) "Locate" else "Refresh", color = Palette.primary)
            }
        }
    }
}

@Composable
private fun PinsScreen(
    state: AppState, onLocate: () -> Unit,
    onNewPin: () -> Unit,
    onPlay: (MusicPin) -> Unit,
    onPlayPinGroup: (List<MusicPin>) -> Unit,
    onMap: (GeoPoint) -> Unit, onDelete: (MusicPin) -> Unit,
    onToggleAutoPlay: (MusicPin) -> Unit,
    onEditPin: (MusicPin) -> Unit,
    onSharePin: (MusicPin) -> Unit,
    onShareTrail: (mob5824.soundtrail.app.data.SoundTrail, List<MusicPin>) -> Unit,
    onImportShareCard: () -> Unit,
    onToggleWatch: (Boolean) -> Unit,
    onSaveRule: (mob5824.soundtrail.app.automation.AutomationRule) -> Unit,
    onDeleteRule: (String) -> Unit,
    onPlayPlaylist: (String) -> Unit,
    onNotice: (String) -> Unit,
    onDropPin: (GeoPoint) -> Unit,
    onDropPinAtNamedPlace: (GeoPoint, String) -> Unit,
    trails: TrailActions,
    onNewTrail: () -> Unit,
    onOpenInsights: () -> Unit,
    onOpenPassport: () -> Unit
) {
    // Open directly on the map; the second and third tabs show the saved pins list and Sound Trails.
    var subTab by rememberSaveable { mutableStateOf(PinsSubTab.MAP) }
    var findQuery by rememberSaveable { mutableStateOf("") }
    var focusedPin by rememberSaveable { mutableStateOf<String?>(null) }
    val ordered = remember(state.pins, state.location) { orderPins(state.pins, state.location) }
    val found = remember(state.pins, findQuery) { PinSearch.matches(state.pins, findQuery) }
    val activeTrail = state.trails.firstOrNull { it.id == state.activeTrailId }
    val activeTrailPinIds = remember(activeTrail, state.pins) {
        if (activeTrail == null) emptyList()
        else SoundTrailLogic.orderedPins(activeTrail, state.pins).map { it.id }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(18.dp))
        BrandHeader()
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Eyebrow("YOUR COLLECTION")
            TextButton(onClick = onOpenInsights) {
                Icon(Icons.Rounded.Insights, null, tint = Palette.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Recap", color = Palette.primary)
            }
        }
        Spacer(Modifier.height(2.dp))
        Text("Your soundspots", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(4.dp))
        Text(
            "${state.pins.size} saved ${if (state.pins.size == 1) "soundspot" else "soundspots"} · " +
                "${state.trails.size} ${if (state.trails.size == 1) "trail" else "trails"} · " +
                if (state.location == null) "newest first" else "nearest first",
            color = Palette.secondary,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(10.dp))
        PinsSubTabToggle(subTab) { subTab = it }
        if (state.pins.isNotEmpty() && subTab != PinsSubTab.TRAILS) {
            Spacer(Modifier.height(8.dp))
            val watching = state.watchStatus.running
            val approvedCount = state.pins.count { it.autoPlayOnArrival }
            val chipShape = RoundedCornerShape(12.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(chipShape)
                    .background(if (watching) Palette.primary.copy(alpha = 0.14f) else Palette.surface)
                    .border(
                        1.dp,
                        if (watching) Palette.primary.copy(alpha = 0.55f) else Palette.border,
                        chipShape
                    )
                    .clickable { onToggleWatch(!watching) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.MyLocation,
                    contentDescription = null,
                    tint = if (watching) Palette.primary else Palette.lilac,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    buildString {
                        append(if (watching) "Arrival alerts active" else "Notify when arriving at a pin")
                        if (approvedCount > 0) {
                            append(" · $approvedCount pre-approved")
                        }
                    },
                    modifier = Modifier.weight(1f),
                    color = if (watching) Palette.primary else Palette.secondary,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (watching) "Turn off" else "Turn on",
                    color = if (watching) Palette.secondary else Palette.primary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        if (state.location == null && state.pins.isNotEmpty() && subTab == PinsSubTab.PINS) {
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onLocate) { Text("Locate me to sort by distance", color = Palette.primary) }
        }
        Spacer(Modifier.height(10.dp))
        when (subTab) {
            PinsSubTab.MAP -> {
                // Finding a soundspot works the same either way round: type a name and the map
                // itself goes to it, so the list and the map are two views of one collection.
                OutlinedTextField(
                    value = findQuery,
                    onValueChange = { text ->
                        findQuery = text.take(60)
                        focusedPin = PinSearch.matches(state.pins, text).firstOrNull()?.id
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Find a soundspot") },
                    placeholder = { Text("Title, artist, or place") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }
                )
                if (findQuery.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    if (found.isEmpty()) {
                        Text("Nothing saved matches that.",
                            color = Palette.muted, style = MaterialTheme.typography.labelMedium)
                    } else {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            found.forEach { pin ->
                                val chosen = pin.id == focusedPin
                                Text(
                                    pin.title.ifBlank { "Untitled" },
                                    color = if (chosen) Palette.background else Palette.text,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clip(RoundedCornerShape(10.dp))
                                        .background(if (chosen) Palette.primary else Palette.surface)
                                        .clickable { focusedPin = pin.id }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                PinMapView(
                    pins = state.pins,
                    userLocation = state.location,
                    focusPin = state.pins.firstOrNull { it.id == focusedPin },
                    trailPinIds = activeTrailPinIds,
                    onPlay = onPlay,
                    onPlayStack = onPlayPinGroup,
                    onMap = onMap,
                    onDelete = onDelete,
                    onDropPin = onDropPin,
                    onDropPinAtNamedPlace = onDropPinAtNamedPlace,
                    onToggleAutoPlay = onToggleAutoPlay,
                    onEditPin = onEditPin,
                    onSharePin = onSharePin,
                    appState = state,
                    onSaveHomeRule = onSaveRule,
                    onDeleteHomeRule = onDeleteRule,
                    onPlayPlaylist = onPlayPlaylist,
                    onPlayTrail = trails.onPlayTrail,
                    onPlayTrailReversed = trails.onPlayTrailReversed,
                    onPlayTrailLeg = trails.onPlayTrailLeg,
                    onSetBetweenPinsPlaylist = trails.onSetBetweenPinsPlaylist,
                    onNotice = onNotice,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
            PinsSubTab.PINS -> {
                LazyColumn(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    if (ordered.isEmpty()) {
                        item {
                            SurfaceCard(Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.Bookmark, null, tint = Palette.lilac,
                                    modifier = Modifier.size(32.dp))
                                Spacer(Modifier.height(10.dp))
                                Text("Your collection starts here", style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(6.dp))
                                Text("Long-press anywhere on the Map tab (or tap Pin on the map) to drop a soundspot.",
                                    color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    items(ordered, key = { it.pin.id }) { nearbyPin ->
                        val pin = nearbyPin.pin
                        PinCard(
                            pin,
                            nearbyPin.distanceMeters,
                            onPlay = { onPlay(pin) },
                            onMap = { onMap(pin.point) },
                            onDelete = { onDelete(pin) },
                            onToggleAutoPlay = { onToggleAutoPlay(pin) },
                            onEdit = { onEditPin(pin) },
                            onShare = { onSharePin(pin) }
                        )
                    }
                    item { Spacer(Modifier.height(20.dp)) }
                }
            }
            PinsSubTab.TRAILS -> {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState())
                ) {
                    TrailsPanel(
                        trails = state.trails,
                        pins = state.pins,
                        playlists = state.playlists,
                        activeTrailId = state.activeTrailId,
                        walkModeTrailId = state.walkModeTrailId,
                        walkModeStopIndex = state.walkModeStopIndex,
                        userLocation = state.location,
                        watchRunning = state.watchStatus.running,
                        onSelectTrail = { id -> trails.onSelectTrail(id) },
                        onPlayTrail = trails.onPlayTrail,
                        onPlayTrailReversed = trails.onPlayTrailReversed,
                        onPlayLegPlaylist = trails.onPlayLegPlaylist,
                        onToggleWalkMode = trails.onToggleWalkMode,
                        onDeleteTrail = trails.onDeleteTrail,
                        onNewTrail = onNewTrail,
                        onShareTrail = onShareTrail,
                        onImportCard = onImportShareCard,
                        onViewOnMap = { id ->
                            trails.onSelectTrail(id)
                            subTab = PinsSubTab.MAP
                        }
                    )
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PrimaryButton("Add pin", onNewPin, Modifier.weight(1f))
            SubtleButton("Passport", onOpenPassport, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
    }
}

private enum class PinsSubTab(val label: String) {
    MAP("Map"), PINS("Pins"), TRAILS("Sound Trails")
}

/** Map, pins list, or Sound Trails — opens on the map first with the list and trails one tap over. */
@Composable
private fun PinsSubTabToggle(selected: PinsSubTab, onSelect: (PinsSubTab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Palette.surface)
            .border(1.dp, Palette.border, RoundedCornerShape(12.dp))
    ) {
        PinsSubTab.entries.forEach { tab ->
            val active = tab == selected
            Box(
                Modifier
                    .weight(1f)
                    .background(if (active) Palette.primary else Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    tab.label,
                    color = if (active) Palette.background else Palette.secondary,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ArrivalPromptDialog(
    decision: PinArrivalDecision,
    onPlayOnce: () -> Unit,
    onAlwaysPlay: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(decision.notificationTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    decision.notificationBody,
                    color = Palette.text,
                    style = MaterialTheme.typography.bodyMedium
                )
                val preview = decision.entries.take(3).joinToString(" · ") { it.title }
                if (preview.isNotBlank()) {
                    Text(
                        preview + if (decision.entries.size > 3) " · +${decision.entries.size - 3} more" else "",
                        color = Palette.secondary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                val alwaysShape = RoundedCornerShape(12.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(alwaysShape)
                        .background(Palette.primary.copy(alpha = 0.16f))
                        .border(1.dp, Palette.primary.copy(alpha = 0.65f), alwaysShape)
                        .clickable(onClick = onAlwaysPlay)
                        .padding(vertical = 11.dp, horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Always play when arriving here",
                        color = Palette.primary,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onPlayOnce) {
                Text("Yes, play", color = Palette.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Not now", color = Palette.secondary)
            }
        },
        containerColor = Palette.elevated
    )
}

@Composable
private fun CarPlayWakeDock(
    status: CarWakeStatus,
    onOpenAsk: () -> Unit,
    onPauseResume: (Boolean) -> Unit,
    onTurnOff: () -> Unit
) {
    val armed = status.phase == CarWakePhase.ARMED
    val paused = status.phase == CarWakePhase.PAUSED
    val accent = when {
        armed -> Palette.lilac
        paused -> Palette.muted
        else -> Palette.primary
    }
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(shape)
            .background(Palette.elevated)
            .border(1.dp, accent.copy(alpha = 0.55f), shape)
            .clickable(onClick = onOpenAsk)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Rounded.DirectionsCar,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    armed -> "Heard “Sound Trail” — listening…"
                    status.phase == CarWakePhase.PROCESSING ->
                        "Car Play · ${status.lastCommand.ifBlank { "Working…" }}"
                    paused -> "Car Play wake word paused"
                    else -> "Car Play · Say “Sound Trail”"
                },
                style = MaterialTheme.typography.labelLarge,
                color = Palette.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val detail = when {
                armed && status.partialTranscript.isNotBlank() -> status.partialTranscript
                !status.lastReply.isNullOrBlank() && status.phase == CarWakePhase.STANDBY -> status.lastReply
                else -> null
            }
            if (!detail.isNullOrBlank()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        TextButton(onClick = { onPauseResume(!paused) }) {
            Text(if (paused) "Resume" else "Pause", color = Palette.primary)
        }
        TextButton(onClick = onTurnOff) {
            Text("Off", color = Palette.coral)
        }
    }
}

@Composable
private fun VerifiedUpdateReadyDock(
    versionName: String,
    canInstallInPlace: Boolean,
    onInstall: () -> Unit,
    onOpenUpdateSettings: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(shape)
            .background(Palette.elevated)
            .border(1.dp, Palette.primary.copy(alpha = 0.55f), shape)
            .clickable(onClick = onOpenUpdateSettings)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Rounded.SystemUpdate,
            contentDescription = null,
            tint = Palette.primary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "Verified update v$versionName ready",
                style = MaterialTheme.typography.labelLarge,
                color = Palette.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "SHA-256 & X.509 release signature verified",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (canInstallInPlace) {
            TextButton(onClick = onInstall) {
                Text("Install", color = Palette.primary)
            }
        } else {
            TextButton(onClick = onOpenUpdateSettings) {
                Text("Details", color = Palette.primary)
            }
        }
    }
}

/** One-time first-install quick setup dialog for Home, GPS Watch, and Car Play wake word. */
@Composable
private fun FirstInstallSetupDialog(
    state: AppState,
    micAvailable: Boolean,
    missingPermissionsCount: Int,
    onRequestAllPermissions: () -> Unit,
    batteryUnrestricted: Boolean,
    onOpenBatterySettings: () -> Unit,
    onSetHomeHere: () -> Unit,
    onToggleWatch: (Boolean) -> Unit,
    onToggleCarWakeWord: (Boolean) -> Unit,
    onOpenHomeSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Eyebrow("QUICK SETUP")
                Spacer(Modifier.height(2.dp))
                Text(
                    "Set up Soundtrail",
                    style = MaterialTheme.typography.titleLarge,
                    color = Palette.text
                )
            }
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Grant permissions and turn on optional shortcuts now, or change them anytime in Settings.",
                    color = Palette.secondary,
                    style = MaterialTheme.typography.bodySmall
                )

                // 1. Runtime permissions (Location, Microphone, Notifications)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Palette.surface)
                        .border(
                            1.dp,
                            if (missingPermissionsCount == 0) Palette.primary.copy(alpha = 0.55f) else Palette.border,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(12.dp)
                ) {
                    Text(
                        if (missingPermissionsCount == 0) "All permissions granted"
                        else "App permissions ($missingPermissionsCount needed)",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (missingPermissionsCount == 0) Palette.primary else Palette.text
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Location (pins, Home & GPS Watch), Microphone (Ask & Car Play), and Notifications (only asks if you want to play).",
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.secondary
                    )
                    if (missingPermissionsCount > 0) {
                        Spacer(Modifier.height(8.dp))
                        PrimaryButton(
                            "Grant permissions",
                            onRequestAllPermissions,
                            Modifier.fillMaxWidth()
                        )
                    }
                }

                // 2. Background battery usage (Unrestricted)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Palette.surface)
                        .border(
                            1.dp,
                            if (batteryUnrestricted) Palette.primary.copy(alpha = 0.55f) else Palette.border,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(12.dp)
                ) {
                    Text(
                        if (batteryUnrestricted) "Background battery: Unrestricted ✓"
                        else "Background battery usage (Unrestricted)",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (batteryUnrestricted) Palette.primary else Palette.text
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Soundtrail runs without a persistent notification. Tap below → App battery usage (or Battery) → Allow background use or choose Unrestricted so playback and GPS Watch keep running.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.secondary
                    )
                    if (!batteryUnrestricted) {
                        Spacer(Modifier.height(8.dp))
                        PrimaryButton(
                            "Open App battery settings",
                            onOpenBatterySettings,
                            Modifier.fillMaxWidth()
                        )
                    }
                }

                // 3. Home spot
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Palette.surface)
                        .border(1.dp, Palette.border, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        if (state.homePlace != null) "Home set (${state.homePlace.label})" else "Set your Home location",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (state.homePlace != null) Palette.primary else Palette.text
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Tap the green house on the map to schedule multiple Home playlists by day & time.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.secondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onSetHomeHere) {
                            Text(
                                if (state.homePlace != null) "Update to here" else "Use current location",
                                color = Palette.primary
                            )
                        }
                        TextButton(onClick = onOpenHomeSettings) {
                            Text("Search address", color = Palette.lilac)
                        }
                    }
                }

                // 4. Arrival & location watch
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Palette.surface)
                        .border(1.dp, Palette.border, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Arrival & location watch", style = MaterialTheme.typography.titleSmall, color = Palette.text)
                        Text(
                            "Runs quietly in the background (no persistent notification) to ask when you arrive at a pin, or auto-play pre-approved pins, Home/pin schedules, and between-pins trails.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Palette.secondary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = state.watchStatus.running,
                        onCheckedChange = onToggleWatch
                    )
                }

                // 3. Car Play wake word
                if (micAvailable) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Palette.surface)
                            .border(1.dp, Palette.border, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Car Play wake word", style = MaterialTheme.typography.titleSmall, color = Palette.text)
                            Text(
                                "Say “Sound Trail” hands-free to play songs or destination playlists.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Palette.secondary
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = state.carWakeStatus.active,
                            onCheckedChange = onToggleCarWakeWord
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = Palette.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Skip for now", color = Palette.secondary)
            }
        },
        containerColor = Palette.elevated
    )
}

/** First-open opt-in prompt for the festive Christmas theme. */
@Composable
private fun ChristmasThemePromptDialog(
    onTurnOn: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Try the Christmas theme?", color = Palette.text)
        },
        text = {
            Text(
                "Dress Soundtrail in evergreen pine, holly red, and warm gold accents. " +
                    "You can turn it on or off anytime in Settings.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.secondary
            )
        },
        confirmButton = {
            TextButton(onClick = onTurnOn) {
                Text("Turn on", color = Palette.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Not now", color = Palette.secondary)
            }
        },
        containerColor = Palette.elevated
    )
}

/** Post-update "What's new" popup showing the version number, Added / Changed / Removed, and scrollable history. */
@Composable
private fun ReleaseNotesDialog(
    notes: ReleaseNotesEntry,
    history: List<ReleaseNotesEntry> = emptyList(),
    onDismiss: () -> Unit
) {
    var showOlder by rememberSaveable(notes.versionCode) { mutableStateOf(false) }
    val olderEntries = remember(notes, history) {
        history.filterNot { it.versionCode == notes.versionCode && it.versionName == notes.versionName }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Eyebrow("WHAT'S NEW")
                Spacer(Modifier.height(2.dp))
                Text(
                    "Soundtrail v${notes.versionName}",
                    style = MaterialTheme.typography.titleLarge,
                    color = Palette.text
                )
            }
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (notes.added.isNotEmpty()) {
                    ReleaseNotesGroup("Added", Palette.primary, notes.added)
                }
                if (notes.changed.isNotEmpty()) {
                    ReleaseNotesGroup("Changed", Palette.lilac, notes.changed)
                }
                if (notes.removed.isNotEmpty()) {
                    ReleaseNotesGroup("Removed", Palette.coral, notes.removed)
                }
                if (olderEntries.isNotEmpty()) {
                    TextButton(onClick = { showOlder = !showOlder }) {
                        Text(
                            if (showOlder) "Hide previous versions" else "Show previous versions (${olderEntries.size})",
                            color = Palette.secondary
                        )
                    }
                    if (showOlder) {
                        olderEntries.forEach { past ->
                            HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))
                            Text(
                                "v${past.versionName}",
                                style = MaterialTheme.typography.titleSmall,
                                color = Palette.text
                            )
                            if (past.added.isNotEmpty()) {
                                ReleaseNotesGroup("Added", Palette.primary, past.added)
                            }
                            if (past.changed.isNotEmpty()) {
                                ReleaseNotesGroup("Changed", Palette.lilac, past.changed)
                            }
                            if (past.removed.isNotEmpty()) {
                                ReleaseNotesGroup("Removed", Palette.coral, past.removed)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Got it", color = Palette.primary)
            }
        },
        containerColor = Palette.elevated
    )
}

@Composable
private fun ReleaseNotesGroup(
    heading: String,
    accent: Color,
    items: List<String>
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            heading.uppercase(Locale.US),
            style = MaterialTheme.typography.labelMedium,
            color = accent
        )
        items.forEach { line ->
            Row(verticalAlignment = Alignment.Top) {
                Text("• ", color = accent, style = MaterialTheme.typography.bodySmall)
                Text(
                    line,
                    color = Palette.text,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
