package mob5824.soundtrail.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mob5824.soundtrail.app.automation.AutomationRule
import mob5824.soundtrail.app.automation.AutomationStore
import mob5824.soundtrail.app.automation.HomePlace
import mob5824.soundtrail.app.automation.LocationWatchService
import mob5824.soundtrail.app.automation.PinArrivalDecision
import mob5824.soundtrail.app.automation.PinArrivalPolicy
import mob5824.soundtrail.app.automation.PinArrivalStateStore
import mob5824.soundtrail.app.data.AppAnalyticsPolicy
import mob5824.soundtrail.app.data.AppAnalyticsStore
import mob5824.soundtrail.app.data.AppMetricKey
import mob5824.soundtrail.app.data.AppSettingsPolicy
import mob5824.soundtrail.app.data.AppSettingsStore
import mob5824.soundtrail.app.data.BackupContents
import mob5824.soundtrail.app.data.BackupException
import mob5824.soundtrail.app.data.BackupFormat
import mob5824.soundtrail.app.data.FileStore
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.data.LegacyServiceCleanup
import mob5824.soundtrail.app.data.ListeningInsights
import mob5824.soundtrail.app.data.ListeningRecap
import mob5824.soundtrail.app.data.ManagedBackup
import mob5824.soundtrail.app.data.ManagedBackupStore
import mob5824.soundtrail.app.data.ManagedBackupStatus
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.data.PassportFormat
import mob5824.soundtrail.app.data.PinIcon
import mob5824.soundtrail.app.data.PinStore
import mob5824.soundtrail.app.data.PlayHistoryStore
import mob5824.soundtrail.app.data.ImportTrack
import mob5824.soundtrail.app.data.Playlist
import mob5824.soundtrail.app.data.PlaylistImporter
import mob5824.soundtrail.app.data.PlaylistItem
import mob5824.soundtrail.app.data.PlaylistStore
import mob5824.soundtrail.app.data.ReleaseNotesEntry
import mob5824.soundtrail.app.data.ReleaseNotesPolicy
import mob5824.soundtrail.app.data.ShareCardFormat
import mob5824.soundtrail.app.data.SoundTrail
import mob5824.soundtrail.app.data.SoundTrailLogic
import mob5824.soundtrail.app.data.StoredAudioFile
import mob5824.soundtrail.app.data.TrailLeg
import mob5824.soundtrail.app.data.TrailStore
import mob5824.soundtrail.app.integrations.AddressGeocoder
import mob5824.soundtrail.app.integrations.AddressMatch
import mob5824.soundtrail.app.integrations.DeviceApps
import mob5824.soundtrail.app.integrations.JellyfinCollection
import mob5824.soundtrail.app.integrations.JellyfinRef
import mob5824.soundtrail.app.integrations.JellyfinService
import mob5824.soundtrail.app.integrations.YouTubeMusicCollection
import mob5824.soundtrail.app.integrations.YouTubeMusicPlaylistScope
import mob5824.soundtrail.app.integrations.YouTubeMusicRef
import mob5824.soundtrail.app.integrations.YouTubeMusicService
import mob5824.soundtrail.app.integrations.MusicLink
import mob5824.soundtrail.app.integrations.CoverArtLoader
import mob5824.soundtrail.app.integrations.CoverArtPolicy
import mob5824.soundtrail.app.integrations.MusicLinkParser
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.integrations.MusicSearchFilter
import mob5824.soundtrail.app.assistant.AssistantAnswer
import mob5824.soundtrail.app.assistant.AssistantHit
import mob5824.soundtrail.app.assistant.AssistantLibrary
import mob5824.soundtrail.app.assistant.AssistantParser
import mob5824.soundtrail.app.assistant.LocationMoodMapper
import mob5824.soundtrail.app.assistant.PlacePlaylistMatcher
import mob5824.soundtrail.app.assistant.TasteAskRanker
import mob5824.soundtrail.app.assistant.toQueueEntry
import mob5824.soundtrail.app.integrations.TrackResult
import mob5824.soundtrail.app.location.DeviceLocation
import mob5824.soundtrail.app.mood.MoodCandidate
import mob5824.soundtrail.app.mood.MoodContext
import mob5824.soundtrail.app.mood.MoodEngine
import mob5824.soundtrail.app.mood.MoodMixer
import mob5824.soundtrail.app.taste.TasteAnswers
import mob5824.soundtrail.app.taste.TasteProfile
import mob5824.soundtrail.app.taste.TasteQuiz
import mob5824.soundtrail.app.taste.TasteStore
import mob5824.soundtrail.app.ui.AppTheme
import mob5824.soundtrail.app.playback.JellyfinPlayer
import mob5824.soundtrail.app.playback.NowPlaying
import mob5824.soundtrail.app.playback.QueueState
import mob5824.soundtrail.app.scrobble.ScrobbleManager
import mob5824.soundtrail.app.playback.LibraryMedia
import mob5824.soundtrail.app.playback.PlaybackHub
import mob5824.soundtrail.app.playback.QueueEntry
import mob5824.soundtrail.app.playback.SleepTimerState
import mob5824.soundtrail.app.playback.toQueueEntry
import mob5824.soundtrail.app.sync.CloudSyncException
import mob5824.soundtrail.app.sync.CloudSyncService
import mob5824.soundtrail.app.sync.PasswordChange
import mob5824.soundtrail.app.sync.SessionRenewal
import mob5824.soundtrail.app.sync.SessionSignOut
import mob5824.soundtrail.app.sync.SyncDeviceSession
import mob5824.soundtrail.app.update.AppUpdateManager
import mob5824.soundtrail.app.update.AppUpdatePhase
import mob5824.soundtrail.app.update.AppUpdatePolicy
import mob5824.soundtrail.app.update.AppUpdateUiState
import mob5824.soundtrail.app.update.CertificateCheck
import mob5824.soundtrail.app.update.InstallDispatch
import mob5824.soundtrail.app.voice.CarWakeStatus
import mob5824.soundtrail.app.voice.CarWakeWordService
import java.io.File
import java.util.UUID

internal data class AppState(
    val pins: List<MusicPin> = emptyList(),
    val location: GeoPoint? = null,
    val locating: Boolean = false,
    val jellyfinConnected: Boolean = false,
    val jellyfinServer: String = "",
    val jellyfinName: String = "",
    val jellyfinServerName: String = "",
    val connectingJellyfin: Boolean = false,
    val searching: Boolean = false,
    val results: List<TrackResult> = emptyList(),
    val searchError: String? = null,
    val searchProvider: MusicProvider = MusicProvider.YOUTUBE_MUSIC,
    /** Whether the search under way is asking for songs, artists or albums. */
    val searchFilter: MusicSearchFilter = MusicSearchFilter.SONG,
    /**
     * Artists or albums a search turned up, when those are not playable.
     *
     * Separate from [results] because a collection is not a song: it opens rather than plays.
     */
    val searchCollections: List<JellyfinCollection> = emptyList(),
    /** Last community-playlist query so Search and Lists share the same live finder state. */
    val playlistQuery: String = "",
    /** Which YouTube Music playlist shelf to search (defaults to listener-curated community playlists). */
    val playlistScope: YouTubeMusicPlaylistScope = YouTubeMusicPlaylistScope.COMMUNITY,
    /** YouTube Music playlists matching [playlistQuery], ready to play, preview, or save. */
    val playlistResults: List<YouTubeMusicCollection> = emptyList(),
    val playlistSearching: Boolean = false,
    val playlistHasSearched: Boolean = false,
    val playlistSearchError: String? = null,
    /** The browse id currently being turned into saved playlist songs, so its row shows progress. */
    val playlistImporting: String? = null,
    /** The browse id currently loading tracks for direct playback. */
    val playlistPlaying: String? = null,
    /** Community playlist currently opened for browsing tracks, playing from a track, or pinning. */
    val previewPlaylist: YouTubeMusicCollection? = null,
    val previewPlaylistTracks: List<TrackResult> = emptyList(),
    val previewPlaylistLoading: Boolean = false,
    val previewPlaylistError: String? = null,
    val playlists: List<mob5824.soundtrail.app.data.Playlist> = emptyList(),
    val trails: List<SoundTrail> = emptyList(),
    val activeTrailId: String? = null,
    val walkModeTrailId: String? = null,
    val walkModeStopIndex: Int = -1,
    val automations: List<AutomationRule> = emptyList(),
    val backupBusy: Boolean = false,
    val syncServer: String = "",
    val syncEffectiveServer: String = CloudSyncService.DEFAULT_SYNC_SERVER,
    val syncUsingCustomServer: Boolean = false,
    val syncEmail: String = "",
    val syncConnected: Boolean = false,
    val syncHasRecoveryKey: Boolean = false,
    val syncBusy: Boolean = false,
    val syncAutoEnabled: Boolean = false,
    val syncLastSyncAt: Long = 0L,
    val syncPendingChanges: Int = 0,
    val syncFailed: Boolean = false,
    val syncError: String? = null,
    val syncRecoveryKey: String? = null,
    /** This device's own session id, so the device list can mark itself without another request. */
    val syncSessionId: String? = null,
    val syncSessionExpiresAt: Long = 0L,
    /** Every signed-in device on the account, newest first. Ids only — never a token. */
    val syncSessions: List<SyncDeviceSession> = emptyList(),
    val syncSessionsLoading: Boolean = false,
    val syncSessionsError: String? = null,
    val syncPasswordBusy: Boolean = false,
    /**
     * When a password change last succeeded, as a timestamp.
     *
     * The form clears on this rather than on the tap, so a refusal — "that is not your current
     * password" — leaves what was typed in place to correct. A success is the only thing that
     * should empty a password field.
     */
    val syncPasswordDone: Long = 0L,
    val syncRepushBusy: Boolean = false,
    /** True while a server history that went backwards has not been re-pushed. */
    val syncRollbackWarning: Boolean = false,
    val jellyfinDownloads: Map<String, JellyfinDownloadProgress> = emptyMap(),
    val offlineAudioFiles: List<OfflineAudioItem> = emptyList(),
    val offlineAudioBusy: Boolean = false,
    val audioStorageBytes: Long = 0L,
    val watchStatus: mob5824.soundtrail.app.automation.WatchStatus = mob5824.soundtrail.app.automation.WatchStatus(),
    /** Automatic on-device snapshots: the switch, the files kept, and whether one is writing. */
    val managedBackups: ManagedBackupStatus = ManagedBackupStatus(),
    val taste: TasteUiState = TasteUiState(),
    /** The Ask tab: what was said or typed, and the answer to it. */
    val assistant: AssistantUiState = AssistantUiState(),
    // ListenBrainz scrobbling (opt-in, off by default)
    val listenBrainzEnabled: Boolean = false,
    val listenBrainzNowPlaying: Boolean = true,
    val listenBrainzTokenMasked: String = "",
    val listenBrainzUser: String = "",
    val listenBrainzConfigured: Boolean = false,
    val listenBrainzPending: Int = 0,
    val listenBrainzError: String = "",
    val listenBrainzStatus: String = "",
    /** True when album cover images should be loaded and shown across lists and playback. */
    val showAlbumCovers: Boolean = CoverArtPolicy.DEFAULT_SHOW_ALBUM_COVERS,
    /** Which InnerTube stream client to try first for YouTube Music ("auto" or a client key). */
    val youTubePreferredClient: String = AppSettingsPolicy.DEFAULT_YOUTUBE_CLIENT,
    /** True when arriving at a pin should send a playlist prompt (or auto-play if pre-approved). */
    val pinArrivalAlerts: Boolean = AppSettingsPolicy.DEFAULT_PIN_ARRIVAL_ALERTS,
    /** Active in-app prompt asking whether to play a place's playlist on arrival. */
    val arrivalPrompt: PinArrivalDecision? = null,
    /** On-device Home spot used to restrict time-based automations so they fire only at home. */
    val homePlace: HomePlace? = null,
    /** True when all time-window automations (without a separate custom place) require being at [homePlace]. */
    val timeRulesOnlyAtHome: Boolean = AppSettingsPolicy.DEFAULT_TIME_RULES_ONLY_AT_HOME,
    /** Live status of the opt-in Car Play hands-free wake-word service ("Sound Trail" / "SoundTrail"). */
    val carWakeStatus: CarWakeStatus = CarWakeStatus(),
    /** True when Car Play wake-word listening should start automatically when Android Auto connects. */
    val carAutoStartWakeWord: Boolean = AppSettingsPolicy.DEFAULT_CAR_AUTO_START_WAKE_WORD,
    /** True when coarse anonymous feature counters may be sent to the configured sync server (off by default). */
    val shareAnonymousAnalytics: Boolean = AppSettingsPolicy.DEFAULT_SHARE_ANONYMOUS_ANALYTICS,
    /** Self-update & X.509 / SHA-256 package verification state. */
    val appUpdate: AppUpdateUiState = AppUpdateUiState(),
    /** Active color palette chosen in Settings (defaults to Default Mint). */
    val appTheme: AppTheme = AppTheme.DEFAULT,
    /** True when optional subtle snowfall particles are enabled for the Christmas theme. */
    val christmasSnowfallEnabled: Boolean = AppSettingsPolicy.DEFAULT_CHRISTMAS_SNOWFALL_ENABLED,
    /** True on first open in December until the listener chooses whether to turn on the Christmas theme. */
    val showChristmasPrompt: Boolean = false,
    /** True on fresh install until the listener finishes or dismisses the Quick Setup dialog. */
    val showFirstInstallSetup: Boolean = false,
    /** Non-null when showing the post-update Release Notes popup (Added / Changed / Removed). */
    val releaseNotes: ReleaseNotesEntry? = null,
    /** Full scrollable release-notes history shown when viewing Release Notes. */
    val releaseNotesHistory: List<ReleaseNotesEntry> = emptyList()
) {
    val christmasThemeEnabled: Boolean get() = appTheme == AppTheme.CHRISTMAS
}

/**
 * Everything the Ask tab renders: the request in progress and the answer to the last one.
 *
 * The microphone itself is not here — it belongs to the activity, which owns the recognizer's
 * lifetime and the permission. What this holds is the words, and what the app found for them.
 */
internal data class AssistantUiState(
    val input: String = "",
    /** True while the microphone is open; the activity reports it back as it changes. */
    val listening: Boolean = false,
    /** The words heard so far, shown while they are still being said. */
    val partial: String = "",
    /** True while the library and the catalogue are being searched. */
    val thinking: Boolean = false,
    /** The sentence the answer says, shown and — when [speakReplies] is on — spoken. */
    val reply: String? = null,
    /** What the answer found, best first. Empty while a request is still being understood. */
    val hits: List<AssistantHit> = emptyList(),
    /** What was asked, so an answer can explain itself. */
    val question: String = "",
    /** True when the reply should be read out loud. */
    val speakReplies: Boolean = true,
    /** Selected local on-device TTS voice preset key (`warm`, `bright`, or `calm`). */
    val voicePresetKey: String = AppSettingsPolicy.DEFAULT_VOICE_PRESET
)

/**
 * The entry quiz: whether it has been taken, and the profile its answers produced.
 *
 * The answers live in [mob5824.soundtrail.app.taste.TasteStore]; this is only what the screen
 * needs to draw. [profile] being null is the ordinary state for anyone who skipped it, and it
 * means mixes score exactly as they did before the quiz existed.
 */
internal data class TasteUiState(
    val completed: Boolean = false,
    val profile: mob5824.soundtrail.app.taste.TasteProfile? = null,
    val summary: String = "",
    /** The stored answers, so re-opening the quiz edits what was given instead of starting over. */
    val answers: TasteAnswers = TasteAnswers(),
    /** True while the quiz screen is open, whether from first run or from the Mood tab. */
    val open: Boolean = false
) {
    /**
     * Whether the quiz should stand in front of the app right now.
     *
     * True on a fresh install (never completed) and whenever it is opened deliberately. The entry
     * gate and the Mood-tab edit are the same screen; this is the one place that decides.
     */
    val showing: Boolean get() = open || !completed
}

internal data class JellyfinDownloadProgress(val receivedBytes: Long, val totalBytes: Long)

internal data class OfflineAudioItem(
    val fileName: String,
    val title: String,
    val detail: String,
    val sizeBytes: Long
)

/** A burst of edits becomes one managed snapshot, not one per tap. */
private const val MANAGED_BACKUP_DEBOUNCE_MS = 15_000L

internal data class PinInput(
    val title: String,
    val artist: String,
    val place: String,
    val note: String,
    val url: String,
    val point: GeoPoint?,
    val autoPlayOnArrival: Boolean = false,
    val editPinId: String? = null,
    val icon: PinIcon = PinIcon.DEFAULT,
    /** Optional album or playlist name attached when pinning an album/playlist to a place. */
    val collectionName: String? = null,
    /** Optional tracks from an attached album/playlist to save as a place-linked playlist. */
    val collectionTracks: List<TrackResult> = emptyList()
)

internal class MainViewModel(application: Application) : AndroidViewModel(application) {
    /** The rolling snapshots; declared before the stores whose writes schedule them. */
    private val localBackups = ManagedBackupStore(application)
    private val arrivalState = PinArrivalStateStore(application)

    // Every store write — a pin, a playlist edit, a sync merge, an import — schedules one
    // debounced managed snapshot. Individual call sites do not have to remember to.
    private val pins = PinStore(application) { scheduleManagedBackup() }
    private val playlists = PlaylistStore(application) { scheduleManagedBackup() }
    private val automations = AutomationStore(application) { scheduleManagedBackup() }
    private val trailStore = TrailStore(application)
    private val playHistory = PlayHistoryStore(application)
    private val appAnalytics = AppAnalyticsStore(application)
    private var analyticsFlushJob: Job? = null
    private var walkModeStopIndex = -1

    private var managedBackupJob: Job? = null
    private val files = FileStore(application)
    private val jellyfin = JellyfinService(application)
    private val youTubeMusic = YouTubeMusicService(application)
    private val scrobbles = ScrobbleManager.get(application)
    private val locationReader = DeviceLocation(application)
    private val apps = DeviceApps(application)
    private val cloudSync = CloudSyncService(application, pins, playlists, automations, files)

    /**
     * The entry quiz's answers. Shares `soundtrail_mood` on purpose: that file is already excluded
     * from every backup and never synced, so the quiz inherits a rule that already exists instead
     * of asking anyone to trust a new one.
     */
    private val tasteStore = TasteStore(application)

    /**
     * The app's one playback hub: the queue, the stream resolution, the media session and the
     * player behind every surface this app has — its own bar, the notification, the lockscreen
     * and Android Auto. Screens render [player] through it, so no two surfaces can ever show a
     * different song.
     */
    private val hub = PlaybackHub.shared(application)
    private val coverArt = CoverArtLoader.shared(application)
    private val appSettings = AppSettingsStore(application)
    private val appUpdater = AppUpdateManager(application)

    /**
     * The app's one player, shared with [mob5824.soundtrail.app.playback.PlaybackService] so
     * the in-app bar and the playback notification always drive the same stream.
     */
    val player: JellyfinPlayer = hub.player
    val queueState: StateFlow<QueueState> = hub.queueState
    val sleepTimer: StateFlow<SleepTimerState> = hub.sleepTimer

    private val _state = MutableStateFlow(
        AppState(
            pins = pins.all(),
            playlists = playlists.all(),
            trails = trailStore.all(),
            activeTrailId = appSettings.walkModeTrailId,
            walkModeTrailId = appSettings.walkModeTrailId,
            walkModeStopIndex = appSettings.walkModeStopIndex,
            automations = automations.all(),
            offlineAudioFiles = buildOfflineAudioItems(playlists.all()),
            audioStorageBytes = files.totalBytes(),
            syncPendingChanges = cloudSync.pendingChangeCount(),
            jellyfinConnected = jellyfin.connected,
            jellyfinServer = jellyfin.serverUrl,
            jellyfinName = jellyfin.userName,
            jellyfinServerName = jellyfin.serverName,
            searchProvider = appSettings.searchProvider,
            managedBackups = ManagedBackupStatus(enabled = localBackups.enabled),
            syncServer = cloudSync.serverUrl,
            syncEffectiveServer = cloudSync.effectiveServerUrl,
            syncUsingCustomServer = cloudSync.isUsingCustomServer,
            syncEmail = cloudSync.accountEmail,
            syncConnected = cloudSync.connected,
            syncHasRecoveryKey = cloudSync.hasRecoveryKey,
            syncAutoEnabled = cloudSync.autoSyncEnabled,
            syncLastSyncAt = cloudSync.lastSyncAt,
            syncSessionId = cloudSync.sessionId,
            syncSessionExpiresAt = cloudSync.sessionExpiresAt,
            syncRollbackWarning = cloudSync.hasRollbackWarning,
            assistant = AssistantUiState(
                speakReplies = appSettings.speakReplies,
                voicePresetKey = appSettings.voicePresetKey
            ),
            listenBrainzEnabled = scrobbles.settings().enabled,
            listenBrainzNowPlaying = scrobbles.settings().announceNowPlaying,
            listenBrainzTokenMasked = scrobbles.settings().maskedToken(),
            listenBrainzUser = scrobbles.settings().userName,
            listenBrainzConfigured = scrobbles.settings().isConfigured(),
            listenBrainzPending = scrobbles.pendingCount(),
            listenBrainzError = scrobbles.lastError.ifBlank { scrobbles.nowPlayingError },
            listenBrainzStatus = scrobbles.currentTrackStatusMessage(),
            showAlbumCovers = coverArt.enabled.value,
            youTubePreferredClient = AppSettingsPolicy.normalizeYouTubeClient(youTubeMusic.preferredClient()),
            pinArrivalAlerts = appSettings.pinArrivalAlerts,
            homePlace = appSettings.homePlace,
            timeRulesOnlyAtHome = appSettings.timeRulesOnlyAtHome,
            carWakeStatus = CarWakeWordService.status.value,
            carAutoStartWakeWord = appSettings.carAutoStartWakeWord,
            shareAnonymousAnalytics = appSettings.shareAnonymousAnalytics,
            appTheme = AppTheme.fromKey(appSettings.appThemeKey),
            christmasSnowfallEnabled = appSettings.christmasSnowfallEnabled,
            showChristmasPrompt = AppSettingsPolicy.shouldPromptChristmasTheme(
                promptShown = appSettings.christmasPromptShown,
                savedThemeKey = if (appSettings.hasExplicitThemeChoice) appSettings.appThemeKey else null,
                month1Based = java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1
            ),
            showFirstInstallSetup = !appSettings.firstInstallSetupPrompted &&
                !tasteStore.completed &&
                pins.all().isEmpty() &&
                playlists.all().isEmpty(),
            appUpdate = appUpdater.readInstalledIdentity().let { identity ->
                AppUpdateUiState(
                    installedVersionName = identity.versionName,
                    installedVersionCode = identity.versionCode,
                    installedSignerSha256 = identity.primarySignerSha256,
                    installedSignerKind = identity.signerKind,
                    storeInstallerLabel = identity.storeLabel,
                    autoCheckEnabled = appSettings.autoCheckUpdates && identity.storeLabel == null,
                    autoDownloadEnabled = appSettings.autoDownloadUpdates && identity.storeLabel == null
                )
            },
            releaseNotes = run {
                val identity = appUpdater.readInstalledIdentity()
                val bundledChangelog = readBundledReleaseChangelog()
                val hasExistingData = tasteStore.completed ||
                    pins.all().isNotEmpty() ||
                    playlists.all().isNotEmpty()
                val show = ReleaseNotesPolicy.shouldShowAfterUpdate(
                    lastSeenVersionCode = appSettings.lastSeenVersionCode,
                    currentVersionCode = identity.versionCode,
                    hasExistingData = hasExistingData
                )
                if (show) {
                    ReleaseNotesPolicy.current(
                        versionCode = identity.versionCode,
                        versionName = identity.versionName,
                        bundledChangelog = bundledChangelog
                    )
                } else {
                    if (appSettings.lastSeenVersionCode <= 0 && identity.versionCode > 0) {
                        appSettings.lastSeenVersionCode = identity.versionCode
                    }
                    null
                }
            },
            releaseNotesHistory = appUpdater.readInstalledIdentity().let { identity ->
                ReleaseNotesPolicy.history(
                    currentVersionCode = identity.versionCode,
                    currentVersionName = identity.versionName,
                    bundledChangelog = readBundledReleaseChangelog()
                )
            },
            taste = tasteStore.profile().let { saved ->
                TasteUiState(
                    completed = tasteStore.completed,
                    profile = saved,
                    summary = saved?.let(TasteQuiz::summary).orEmpty(),
                    answers = tasteStore.answers(),
                    open = !tasteStore.completed
                )
            }
        )
    )
    val state = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    /**
     * Sentences for the phone to say out loud. The speaking engine belongs to the activity (it
     * owns an Android service and its lifetime), so the words are handed over rather than spoken
     * here; when the listener has speech replies switched off, nothing is emitted at all.
     */
    private val _speech = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val speech = _speech.asSharedFlow()

    init {
        // An upgrade away from the streaming services: remove what they left behind, once, before
        // anything else reads the library — and before the first sync, so the rows that go are
        // tombstoned to the listener's other devices in that same push instead of the next one.
        viewModelScope.launch {
            val cleanup = withContext(Dispatchers.IO) {
                runCatching { LegacyServiceCleanup.runOnce(application, pins, playlists) }.getOrNull()
            }
            if (cleanup != null && !cleanup.isEmpty) {
                val kept = playlists.all()
                _state.update {
                    it.copy(playlists = kept, offlineAudioFiles = buildOfflineAudioItems(kept))
                }
                recordCloudSyncChanges()
                notify(cleanup.message())
            }
            // On start: ask the server whether this session is still the one it issued, and renew
            // it if expiry is inside a week. Throttled to once a day inside refreshSession, because
            // renewing kills the old token and doing that per request would be self-inflicted
            // sign-out. A lost session is reported before any sync is attempted on top of it.
            if (cloudSync.connected) refreshSyncSession()
            if (cloudSync.autoSyncEnabled && cloudSync.connected && cloudSync.hasRecoveryKey) {
                runCloudSync(showMessages = false)
            }
            recordAppMetric(AppMetricKey.APP_LAUNCHES)
        }
        // Read the snapshot list off the main thread. No snapshot is taken just for opening the
        // app: a launch that changed nothing would only push a real earlier version out of the
        // ten kept. Every store write schedules one, and "Back up now" writes on demand.
        viewModelScope.launch {
            val kept = withContext(Dispatchers.IO) {
                runCatching { localBackups.list() }.getOrDefault(emptyList())
            }
            _state.update { it.copy(managedBackups = it.managedBackups.copy(backups = kept)) }
        }
        refreshDeviceStatus()
        walkModeStopIndex = appSettings.walkModeStopIndex
        viewModelScope.launch {
            LocationWatchService.status.collect { live ->
                _state.update {
                    it.copy(
                        watchStatus = live,
                        location = live.location ?: it.location
                    )
                }
            }
        }
        viewModelScope.launch {
            LocationWatchService.walkAdvances.collect { event ->
                walkModeStopIndex = event.stopIndex
                _state.update {
                    it.copy(
                        walkModeTrailId = event.trailId,
                        walkModeStopIndex = event.stopIndex
                    )
                }
                notify("Arrived at stop ${event.stopIndex + 1}/${event.totalStops}: ${event.stopTitle}")
            }
        }
        viewModelScope.launch {
            LocationWatchService.pinApprovalChanges.collect { changedPinId ->
                val fresh = pins.all()
                _state.update { current ->
                    current.copy(
                        pins = fresh,
                        arrivalPrompt = current.arrivalPrompt?.takeUnless {
                            it.pin.id == changedPinId || changedPinId in it.clusterPinIds
                        }
                    )
                }
                scheduleManagedBackup()
                recordCloudSyncChanges()
            }
        }
        viewModelScope.launch {
            CarWakeWordService.status.collect { live ->
                _state.update { it.copy(carWakeStatus = live) }
            }
        }
        viewModelScope.launch {
            CarWakeWordService.events.collect { event ->
                val freshPins = if (event.pinsChanged) {
                    withContext(Dispatchers.IO) { pins.all() }
                } else {
                    null
                }
                _state.update { current ->
                    current.copy(
                        pins = freshPins ?: current.pins,
                        assistant = current.assistant.copy(
                            thinking = false,
                            listening = false,
                            partial = "",
                            question = event.question,
                            reply = event.reply,
                            hits = event.hits
                        )
                    )
                }
                if (event.pinsChanged) {
                    scheduleManagedBackup()
                    recordCloudSyncChanges()
                }
            }
        }
        viewModelScope.launch {
            AppUpdateManager.installEvents.collect { (ok, message) ->
                _state.update { current ->
                    current.copy(
                        appUpdate = current.appUpdate.copy(
                            phase = if (ok) AppUpdatePhase.UP_TO_DATE else AppUpdatePhase.VERIFIED_READY,
                            statusMessage = if (ok) message else current.appUpdate.statusMessage,
                            error = if (ok) null else message
                        )
                    )
                }
                notify(message)
            }
        }
        // Anything the hub could not play is something the listener should read.
        viewModelScope.launch { hub.messages.collect { notify(it) } }
    }

    fun notify(message: String) { _messages.tryEmit(message) }

    fun refreshDeviceStatus() {
        _state.update {
            it.copy(
                jellyfinConnected = jellyfin.connected,
                syncServer = cloudSync.serverUrl,
                syncEffectiveServer = cloudSync.effectiveServerUrl,
                syncUsingCustomServer = cloudSync.isUsingCustomServer,
                syncEmail = cloudSync.accountEmail,
                syncConnected = cloudSync.connected,
                syncHasRecoveryKey = cloudSync.hasRecoveryKey,
                syncAutoEnabled = cloudSync.autoSyncEnabled,
                syncLastSyncAt = cloudSync.lastSyncAt,
                syncSessionId = cloudSync.sessionId,
                syncSessionExpiresAt = cloudSync.sessionExpiresAt,
                syncRollbackWarning = cloudSync.hasRollbackWarning,
                syncPendingChanges = cloudSync.pendingChangeCount()
            )
        }
        maybeAutoCheckForUpdates()
    }

    fun locate() {
        if (_state.value.locating) return
        _state.update { it.copy(locating = true) }
        viewModelScope.launch {
            try {
                val point = locationReader.locate()
                _state.update { it.copy(location = point) }
                advanceWalkModeIfArrived(point)
                if (_state.value.walkModeTrailId == null &&
                    _state.value.pinArrivalAlerts &&
                    !watchRunning
                ) {
                    checkForegroundPinArrival(point)
                }
                notify("Location ready. Coordinates are used only for your saved pins and opt-in automations.")
            } catch (e: Exception) {
                notify(e.message ?: "Couldn't find your location.")
            } finally {
                _state.update { it.copy(locating = false) }
            }
        }
    }

    // ----- Jellyfin: the user's own server -----

    /**
     * Signs in to the user's Jellyfin server. The address, the username, and the password go
     * only to that server; the password is not stored, and the returned token is encrypted
     * with Android Keystore like the other providers' tokens.
     */
    fun connectJellyfin(server: String, user: String, password: String) {
        if (_state.value.connectingJellyfin) return
        _state.update { it.copy(connectingJellyfin = true) }
        viewModelScope.launch {
            try {
                val name = jellyfin.connect(server, user, password)
                _state.update {
                    it.copy(
                        jellyfinConnected = true,
                        jellyfinServer = jellyfin.serverUrl,
                        jellyfinName = jellyfin.userName.ifBlank { name },
                        jellyfinServerName = jellyfin.serverName
                    )
                }
                notify("Connected to ${jellyfin.serverName.ifBlank { "your Jellyfin server" }} as $name.")
            } catch (e: Exception) {
                notify(e.message ?: "Could not reach your Jellyfin server.")
            } finally {
                _state.update {
                    it.copy(
                        connectingJellyfin = false,
                        jellyfinConnected = jellyfin.connected,
                        jellyfinServer = jellyfin.serverUrl,
                        jellyfinName = jellyfin.userName,
                        jellyfinServerName = jellyfin.serverName
                    )
                }
            }
        }
    }

    fun disconnectJellyfin() {
        // Clear locally first; the sign-out call is best-effort and cannot race a reconnect.
        val previous = jellyfin.disconnect()
        val server = _state.value.jellyfinServer
        hub.stopPlayback()
        _state.update {
            it.copy(
                jellyfinConnected = false,
                jellyfinName = "",
                results = emptyList(),
                searchError = null,
                playlistResults = emptyList(),
                playlistSearchError = null
            )
        }
        notify("Jellyfin disconnected on this device.")
        if (previous != null && server.isNotBlank()) {
            viewModelScope.launch { jellyfin.revokeAccessToken(server, previous) }
        }
    }

    /**
     * Plays one song now: a Jellyfin item reached from somewhere other than a list, or a single
     * track with no list around it. Everything else goes through the queue — see [playPin] and
     * [playPlaylistItemUnified] — so next and previous know where to go.
     */
    fun playJellyfin(link: MusicLink, title: String, artist: String) {
        hub.playEntry(
            QueueEntry(
                mediaId = LibraryMedia.song(link.url),
                title = title.ifBlank { "Jellyfin song" },
                artist = artist,
                provider = link.provider,
                url = link.url
            )
        )
    }

    /**
     * Plays a pinned song with the whole pins list queued around it, so the notification, the
     * lockscreen and the car can step along the trail without going back to the map.
     */
    fun playPin(pin: mob5824.soundtrail.app.data.MusicPin) {
        val linkedCollection = _state.value.playlists.firstOrNull { list ->
            list.items.isNotEmpty() &&
                list.name.equals(pin.title.trim(), ignoreCase = true) &&
                (list.place.isBlank() || list.place.equals(pin.place.trim(), ignoreCase = true))
        }
        if (linkedCollection != null) {
            playPlaylist(linkedCollection.id)
            return
        }
        val pins = _state.value.pins
        hub.play(pins.map { it.toQueueEntry() }, pins.indexOfFirst { it.id == pin.id })
    }

    /** Plays a playlist song in the context of its playlist, preferring an offline copy. */
    fun playPlaylistItemUnified(item: PlaylistItem) {
        val playlist = _state.value.playlists.firstOrNull { list -> list.items.any { it.id == item.id } }
        if (playlist == null) {
            hub.playEntry(item.toQueueEntry())
            return
        }
        hub.playPlaylistItem(item, playlist.items, playlist.name)
    }

    /** Plays a search result from the listener's own Jellyfin server. */
    fun playTrackResult(track: TrackResult) {
        hub.playEntry(
            QueueEntry(
                mediaId = LibraryMedia.song(track.url),
                title = track.title,
                artist = track.artist,
                provider = track.provider,
                url = track.url
            )
        )
    }

    fun togglePlayback() = hub.toggle()

    /** Ends playback and clears the queue behind every surface: bar, notification and car. */
    fun stopPlayback() = hub.stopPlayback()

    fun skipToNext() = hub.skipToNext()

    fun skipToPrevious() = hub.skipToPrevious()

    fun seekTo(positionMs: Long) = hub.seekTo(positionMs)

    fun toggleShuffle() {
        val enabled = hub.toggleShuffle()
        notify(if (enabled) "Shuffle on." else "Shuffle off.")
    }

    fun cycleRepeatMode() {
        val mode = hub.cycleRepeatMode()
        notify(
            when (mode) {
                mob5824.soundtrail.app.playback.RepeatMode.OFF -> "Repeat off."
                mob5824.soundtrail.app.playback.RepeatMode.ALL -> "Repeating queue."
                mob5824.soundtrail.app.playback.RepeatMode.ONE -> "Repeating current track."
            }
        )
    }

    fun jumpToQueueIndex(index: Int) = hub.jumpToQueueIndex(index)

    fun moveQueueItem(fromIndex: Int, toIndex: Int) = hub.moveQueueItem(fromIndex, toIndex)

    fun removeFromQueue(index: Int) = hub.removeFromQueue(index)

    fun queueTrackResult(track: TrackResult) {
        hub.addToQueue(
            QueueEntry(
                mediaId = LibraryMedia.song(track.url),
                title = track.title,
                artist = track.artist,
                provider = track.provider,
                url = track.url
            )
        )
    }

    fun queuePlaylistItem(item: PlaylistItem) {
        hub.addToQueue(item.toQueueEntry())
    }

    fun playPinGroup(group: List<MusicPin>) {
        if (group.isEmpty()) return
        hub.playPins(group, 0)
    }

    // ----- Sleep timer (with gentle fade-out) -----

    fun setSleepTimerMinutes(minutes: Int) = hub.setSleepTimerMinutes(minutes)

    fun setSleepTimerEndOfTrack() = hub.setSleepTimerEndOfTrack()

    fun cancelSleepTimer() = hub.cancelSleepTimer()

    // ----- Quick-Pin snapshot for home-screen widget & launcher shortcut -----

    /** Returns the currently playing track's (title, artist, url) if one is active. */
    fun currentTrackForQuickPin(): Triple<String, String, String>? {
        val entry = hub.currentEntry()
        val playing = player.state.value
        val title = entry?.title?.takeIf { it.isNotBlank() } ?: playing?.title?.takeIf { it.isNotBlank() } ?: return null
        val artist = entry?.artist ?: playing?.artist.orEmpty()
        val url = entry?.url.orEmpty()
        return Triple(title, artist, url)
    }

    // ----- Sound Trails (multi-pin route stories + walk mode) -----

    fun createTrail(
        name: String,
        note: String,
        pinIds: List<String>,
        legs: List<TrailLeg> = emptyList()
    ): Boolean {
        val cleanName = name.trim().take(60)
        val uniqueIds = pinIds.distinct()
        if (cleanName.isBlank() || uniqueIds.size < 2) {
            notify("Give the trail a name and pick at least two soundspots.")
            return false
        }
        val validPairs = (0 until uniqueIds.size - 1).mapTo(HashSet()) { uniqueIds[it] to uniqueIds[it + 1] }
        val cleanLegs = legs.filter { (it.fromPinId to it.toPinId) in validPairs && it.playlistId.isNotBlank() }
            .distinctBy { it.fromPinId to it.toPinId }
        val trail = SoundTrail(
            id = SoundTrailLogic.newId(),
            name = cleanName,
            note = note.trim().take(200),
            pinIds = uniqueIds,
            createdAt = System.currentTimeMillis(),
            legs = cleanLegs
        )
        val updated = trailStore.save(trail)
        _state.update { it.copy(trails = updated, activeTrailId = trail.id) }
        recordAppMetric(AppMetricKey.TRAILS_CREATED)
        notify("Saved Sound Trail \u201C${trail.name}\u201D.")
        return true
    }

    /**
     * Assigns (or updates) a dedicated between-pins driving playlist from [fromPinId] to [toPinId].
     *
     * Updates an existing trail if those two pins are already consecutive stops; otherwise creates
     * a 2-stop Sound Trail linking them so both map taps and "going from A to B" voice requests
     * work immediately.
     */
    fun setBetweenPinsPlaylist(fromPinId: String, toPinId: String, playlistId: String) {
        if (fromPinId == toPinId || playlistId.isBlank()) return
        val snapshot = _state.value
        val fromPin = snapshot.pins.firstOrNull { it.id == fromPinId } ?: return
        val toPin = snapshot.pins.firstOrNull { it.id == toPinId } ?: return
        val playlist = snapshot.playlists.firstOrNull { it.id == playlistId } ?: return
        val fromLabel = fromPin.place.ifBlank { fromPin.title }
        val toLabel = toPin.place.ifBlank { toPin.title }

        fun findConsecutivePair(trail: SoundTrail, a: String, b: String): Boolean {
            for (i in 0 until trail.pinIds.size - 1) {
                if (trail.pinIds[i] == a && trail.pinIds[i + 1] == b) return true
            }
            return false
        }

        val forwardTrail = snapshot.trails.firstOrNull { findConsecutivePair(it, fromPinId, toPinId) }
        val reverseTrail = if (forwardTrail == null) {
            snapshot.trails.firstOrNull { findConsecutivePair(it, toPinId, fromPinId) }
        } else {
            null
        }
        val targetTrail = forwardTrail ?: reverseTrail
        val savedTrail = if (targetTrail != null) {
            val legFrom = if (forwardTrail != null) fromPinId else toPinId
            val legTo = if (forwardTrail != null) toPinId else fromPinId
            val kept = targetTrail.legs.filterNot { it.fromPinId == legFrom && it.toPinId == legTo }
            targetTrail.copy(legs = kept + TrailLeg(fromPinId = legFrom, toPinId = legTo, playlistId = playlistId))
        } else {
            SoundTrail(
                id = SoundTrailLogic.newId(),
                name = "$fromLabel \u2192 $toLabel".take(60),
                note = "",
                pinIds = listOf(fromPinId, toPinId),
                createdAt = System.currentTimeMillis(),
                legs = listOf(TrailLeg(fromPinId = fromPinId, toPinId = toPinId, playlistId = playlistId))
            )
        }
        val updated = trailStore.save(savedTrail)
        _state.update { it.copy(trails = updated, activeTrailId = savedTrail.id) }
        notify("Set \u201C${playlist.name}\u201D for $fromLabel \u2192 $toLabel.")
    }

    /** Starts a between-pins driving playlist and pins its trail as the active route. */
    fun playTrailLeg(trailId: String, playlistId: String) {
        appSettings.setWalkSession(trailId, 0)
        _state.update {
            it.copy(
                activeTrailId = trailId,
                walkModeTrailId = trailId,
                walkModeStopIndex = 0
            )
        }
        playPlaylist(playlistId)
    }

    fun deleteTrail(id: String) {
        val updated = trailStore.delete(id)
        if (_state.value.walkModeTrailId == id) {
            walkModeStopIndex = -1
            appSettings.setWalkSession(null, -1)
        }
        _state.update { current ->
            current.copy(
                trails = updated,
                activeTrailId = if (current.activeTrailId == id) null else current.activeTrailId,
                walkModeTrailId = if (current.walkModeTrailId == id) null else current.walkModeTrailId,
                walkModeStopIndex = if (current.walkModeTrailId == id) -1 else current.walkModeStopIndex
            )
        }
        notify("Sound Trail removed.")
    }

    fun selectTrail(id: String?) {
        _state.update { it.copy(activeTrailId = id) }
    }

    fun playTrail(id: String, reversed: Boolean = false) {
        val rawTrail = _state.value.trails.firstOrNull { it.id == id } ?: return
        val trail = if (reversed) SoundTrailLogic.reversed(rawTrail) else rawTrail
        val stops = SoundTrailLogic.orderedPins(trail, _state.value.pins)
        if (stops.isEmpty()) {
            notify("None of the soundspots in that trail are still saved.")
            return
        }
        walkModeStopIndex = 0
        if (_state.value.walkModeTrailId == id) {
            appSettings.setWalkSession(id, 0)
            _state.update { it.copy(walkModeStopIndex = 0) }
        }
        val queue = SoundTrailLogic.buildTrailQueue(trail, stops, _state.value.playlists)
        if (queue.isNotEmpty()) {
            hub.play(queue, 0)
        } else {
            hub.playPins(stops, 0)
        }
        val dirTag = if (reversed) " (reversed)" else ""
        notify("Playing \u201C${trail.name}\u201D$dirTag (${stops.size} stops).")
    }

    fun toggleTrailWalkMode(id: String) {
        val current = _state.value.walkModeTrailId
        if (current == id) {
            walkModeStopIndex = -1
            appSettings.setWalkSession(null, -1)
            _state.update { it.copy(walkModeTrailId = null, walkModeStopIndex = -1) }
            notify("Trail Walk Mode turned off.")
            return
        }
        val trail = _state.value.trails.firstOrNull { it.id == id } ?: return
        walkModeStopIndex = -1
        appSettings.setWalkSession(trail.id, -1)
        recordAppMetric(AppMetricKey.WALK_MODE_SESSIONS)
        _state.update {
            it.copy(
                walkModeTrailId = trail.id,
                walkModeStopIndex = -1,
                activeTrailId = trail.id
            )
        }
        val hasPerm = locationReader.hasPermission()
        if (hasPerm && !watchRunning) {
            runCatching { LocationWatchService.start(getApplication()) }
        }
        _state.value.location?.let { advanceWalkModeIfArrived(it) }
        if (hasPerm) {
            notify("Hands-free GPS Walk Mode active for \u201C${trail.name}\u201D — stops advance automatically as you move.")
        } else {
            notify("Walk Mode active for \u201C${trail.name}\u201D — grant location permission or tap Locate along the route.")
        }
    }

    private fun advanceWalkModeIfArrived(point: GeoPoint) {
        val trailId = _state.value.walkModeTrailId ?: return
        val trail = _state.value.trails.firstOrNull { it.id == trailId } ?: return
        val stops = SoundTrailLogic.orderedPins(trail, _state.value.pins)
        val next = SoundTrailLogic.nextStopForLocation(stops, point, walkModeStopIndex) ?: return
        walkModeStopIndex = next
        appSettings.setWalkSession(trail.id, next)
        _state.update { it.copy(walkModeStopIndex = next) }
        val stopEntries = stops.map { it.toQueueEntry() }.filter { it.hasSource }
        if (stopEntries.isNotEmpty()) {
            hub.playWithFade(stopEntries, next.coerceIn(0, stopEntries.lastIndex))
        } else {
            hub.playPins(stops, next)
        }
        val stop = stops[next]
        notify("Arrived at stop ${next + 1}/${stops.size}: ${stop.title}")
    }

    // ----- On-device Listening Insights (Your Sound Map & Recap) -----

    fun buildListeningRecap(): ListeningRecap {
        val current = _state.value
        return ListeningInsights.build(
            pins = current.pins,
            playlists = current.playlists,
            trails = current.trails,
            plays = playHistory.all()
        )
    }

    fun clearPlayHistory() {
        playHistory.clear()
        notify("Local play history cleared.")
    }

    fun setShareAnonymousAnalytics(enabled: Boolean) {
        appSettings.shareAnonymousAnalytics = enabled
        if (!enabled) {
            analyticsFlushJob?.cancel()
            appAnalytics.clearPending()
        }
        _state.update { it.copy(shareAnonymousAnalytics = enabled) }
        notify(
            if (enabled) "Anonymous app usage counts enabled for ${cloudSync.effectiveServerUrl}."
            else "Anonymous app usage counts turned off."
        )
    }

    private fun recordAppMetric(metric: AppMetricKey) {
        if (!appSettings.shareAnonymousAnalytics) return
        appAnalytics.recordIfEnabled(metric, enabled = true)
        maybeFlushAnonymousAnalytics(force = false)
    }

    private fun maybeFlushAnonymousAnalytics(force: Boolean) {
        if (!appSettings.shareAnonymousAnalytics) return
        if (analyticsFlushJob?.isActive == true) return
        val pending = appAnalytics.pendingDeltas()
        val now = System.currentTimeMillis()
        if (!AppAnalyticsPolicy.shouldAutoFlush(
                enabled = true,
                pending = pending,
                lastFlushAtMs = appAnalytics.lastFlushAtMs(),
                nowMs = now,
                force = force
            )
        ) {
            return
        }
        val versionName = _state.value.appUpdate.installedVersionName
        val payload = AppAnalyticsPolicy.buildAnonymousPayload(versionName, pending) ?: return
        analyticsFlushJob = viewModelScope.launch(Dispatchers.IO) {
            val sent = runCatching { cloudSync.submitAnonymousAnalytics(payload) }.isSuccess
            if (sent) {
                appAnalytics.acknowledgeFlush(pending)
            }
        }
    }

    // ----- Themes & post-update release notes -----

    fun setAppTheme(theme: AppTheme) {
        appSettings.appThemeKey = theme.key
        appSettings.christmasPromptShown = true
        _state.update {
            it.copy(
                appTheme = theme,
                showChristmasPrompt = false
            )
        }
        notify("${theme.label} theme selected.")
    }

    fun setChristmasThemeEnabled(enabled: Boolean) {
        setAppTheme(if (enabled) AppTheme.CHRISTMAS else AppTheme.DEFAULT)
    }

    fun setChristmasSnowfallEnabled(enabled: Boolean) {
        appSettings.christmasSnowfallEnabled = enabled
        _state.update { it.copy(christmasSnowfallEnabled = enabled) }
    }

    fun answerChristmasPrompt(enable: Boolean) {
        appSettings.appThemeKey = if (enable) AppTheme.CHRISTMAS.key else AppTheme.DEFAULT.key
        appSettings.christmasPromptShown = true
        _state.update {
            it.copy(
                appTheme = if (enable) AppTheme.CHRISTMAS else AppTheme.DEFAULT,
                showChristmasPrompt = false
            )
        }
        if (enable) notify("Christmas theme turned on — change anytime in Settings.")
    }

    fun dismissFirstInstallSetup() {
        appSettings.firstInstallSetupPrompted = true
        _state.update { it.copy(showFirstInstallSetup = false) }
    }

    fun setHomeFromCurrentLocation() {
        val loc = _state.value.location?.takeIf { it.isValid() }
        if (loc != null) {
            saveHomePlace(loc, HomePlace.DEFAULT_LABEL, HomePlace.DEFAULT_RADIUS_METERS)
        } else {
            locate()
            notify("Finding your location — tap Set Home again once GPS locks.")
        }
    }

    /**
     * One-tap "Pin what's playing here": when a valid GPS fix and playable track link are ready,
     * saves the pin immediately without opening the editor and returns true; otherwise returns
     * false so the caller can open the prefilled Pin Editor.
     */
    fun quickPinCurrentSong(): Boolean {
        val point = _state.value.location?.takeIf { it.isValid() } ?: return false
        val current = hub.currentEntry() ?: return false
        val link = current.url?.let(MusicLinkParser::fromText) ?: return false
        val title = current.title.trim().takeIf { it.isNotEmpty() } ?: return false
        return addPin(
            PinInput(
                title = title,
                artist = current.artist,
                place = "Here",
                note = "",
                url = link.url,
                point = point
            )
        )
    }

    fun dismissReleaseNotes() {
        val currentCode = _state.value.appUpdate.installedVersionCode
        if (currentCode > 0) {
            appSettings.lastSeenVersionCode = currentCode
        }
        _state.update { it.copy(releaseNotes = null) }
    }

    fun openReleaseNotes() {
        val update = _state.value.appUpdate
        _state.update {
            it.copy(
                releaseNotes = ReleaseNotesPolicy.current(
                    versionCode = update.installedVersionCode,
                    versionName = update.installedVersionName,
                    bundledChangelog = readBundledReleaseChangelog()
                )
            )
        }
    }

    private fun readBundledReleaseChangelog(): String {
        val encoded = runCatching {
            getApplication<Application>().getString(R.string.release_changelog_b64)
        }.getOrDefault("")
        return ReleaseNotesPolicy.decodeBundledChangelog(encoded)
    }

    // ----- Ask: talking to the app, and the answer coming back -----

    /** What was typed or spoken, as it is typed or heard. */
    fun setAssistantInput(text: String) {
        _state.update { it.copy(assistant = it.assistant.copy(input = text.take(400))) }
    }

    /**
     * The activity's report of the microphone: whether it is open, and the words so far. The
     * words are shown while they are still being said, so a misheard request can be seen and
     * stopped rather than discovered after the fact.
     */
    fun setAssistantListening(listening: Boolean, partial: String = "") {
        _state.update {
            it.copy(assistant = it.assistant.copy(listening = listening, partial = partial))
        }
    }

    /** Whether answers are read out loud. Off means the reply is only on screen. */
    fun setAssistantSpeakReplies(enabled: Boolean) {
        appSettings.speakReplies = enabled
        _state.update { it.copy(assistant = it.assistant.copy(speakReplies = enabled)) }
    }

    /** Selects one of the three on-device local voice styles for spoken replies. */
    fun setAssistantVoicePreset(presetKey: String) {
        val normalized = mob5824.soundtrail.app.voice.VoicePreset.fromKey(presetKey).key
        appSettings.voicePresetKey = normalized
        _state.update { it.copy(assistant = it.assistant.copy(voicePresetKey = normalized)) }
    }

    /** Opt-in automatic start of Car Play wake-word listening when Android Auto connects. */
    fun setCarAutoStartWakeWord(enabled: Boolean) {
        appSettings.carAutoStartWakeWord = enabled
        _state.update { it.copy(carAutoStartWakeWord = enabled) }
        notify(
            if (enabled) "Car Play wake word will start automatically when Android Auto connects."
            else "Car Play wake word will only start when you turn it on manually."
        )
    }

    /** One-tap Taste Quiz playback triggered from the Home widget, Quick Settings tile, or app shortcut. */
    fun playTasteFromShortcut() {
        ask("play music")
    }

    /**
     * Takes a request — typed, or what the microphone heard — and answers it.
     *
     * A description of a feeling goes to the mood reader, which is what that engine is for. A
     * song goes to the listener's own library first, and then — when a Jellyfin server is
     * connected — to that server's catalogue, so the request works even for songs that were
     * never saved here. Whatever is found is played through the same single player as everything
     * else, queued in the order it is listed.
     */
    fun ask(text: String = _state.value.assistant.input) {
        if (_state.value.assistant.thinking) return
        val said = text.trim().take(400)
        if (said.isNotBlank()) recordAppMetric(AppMetricKey.ASSISTANT_QUERIES)
        if (said.isBlank()) {
            answer("Say or type what you would like to hear.", emptyList(), said)
            return
        }
        AssistantParser.findMusic(said)?.let { find ->
            answerMoodRequest(find.text, said)
            return
        }
        val routeRequest = AssistantParser.route(said)
        if (routeRequest != null) {
            val snapshot = _state.value
            val leg = SoundTrailLogic.findLegBetweenPlaces(
                fromPlace = routeRequest.from,
                toPlace = routeRequest.to,
                trails = snapshot.trails,
                pins = snapshot.pins,
                playlists = snapshot.playlists
            )
            if (leg != null) {
                appSettings.setWalkSession(leg.trail.id, 0)
                _state.update {
                    it.copy(
                        activeTrailId = leg.trail.id,
                        walkModeTrailId = leg.trail.id,
                        walkModeStopIndex = 0,
                        assistant = it.assistant.copy(input = "")
                    )
                }
                hub.play(leg.entries, 0)
                val hits = leg.playlist.items.map { item ->
                    AssistantHit(
                        title = item.title.ifBlank { "Untitled song" },
                        artist = item.artist,
                        provider = item.provider,
                        detail = leg.playlist.name,
                        itemId = item.id,
                        url = item.url,
                        localFile = item.localFile
                    )
                }
                val fromLabel = leg.fromPin.place.ifBlank { leg.fromPin.title }
                val toLabel = leg.toPin.place.ifBlank { leg.toPin.title }
                answer(
                    "Playing \u201C${leg.playlist.name}\u201D for the ride from $fromLabel to $toLabel.",
                    hits,
                    said
                )
                return
            }
        }
        (routeRequest?.to ?: AssistantParser.destination(said))?.let { destination ->
            val snapshot = _state.value
            // Voice / Ask tie-breaker: if a saved Sound Trail visits this destination, pin it as
            // the active route so leaving Home prioritizes that trail's between-pins leg playlists.
            val matchingTrail = SoundTrailLogic.findTrailForDestination(
                destination = destination,
                trails = snapshot.trails,
                pins = snapshot.pins
            )
            if (matchingTrail != null) {
                appSettings.setWalkSession(matchingTrail.id, 0)
                _state.update {
                    it.copy(
                        activeTrailId = matchingTrail.id,
                        walkModeTrailId = matchingTrail.id,
                        walkModeStopIndex = 0
                    )
                }
            }
            val match = PlacePlaylistMatcher.match(
                destination = destination,
                playlists = snapshot.playlists,
                automations = snapshot.automations,
                pins = snapshot.pins,
                trails = snapshot.trails
            )
            if (match != null) {
                val playable = AssistantAnswer.playable(match.hits)
                if (playable.isNotEmpty()) {
                    hub.play(playable.map { it.toQueueEntry() }, 0)
                }
                val sentence = PlacePlaylistMatcher.replySentence(destination, match)
                _state.update { it.copy(assistant = it.assistant.copy(input = "")) }
                answer(sentence, match.hits, said)
                return
            }
            val locationMood = LocationMoodMapper.forDestination(destination)
            if (locationMood != null) {
                playLocationMoodCommunityPlaylist(locationMood, said)
                return
            }
            val sentence = PlacePlaylistMatcher.replySentence(destination, null)
            _state.update { it.copy(assistant = it.assistant.copy(input = "")) }
            answer(sentence, emptyList(), said)
            return
        }
        AssistantParser.communityPlaylist(said)?.let { topic ->
            _state.update {
                it.copy(
                    assistant = it.assistant.copy(
                        thinking = true, input = "", question = said, reply = null, hits = emptyList()
                    )
                )
            }
            viewModelScope.launch {
                try {
                    val playlistsFound = TasteAskRanker.rankCommunityPlaylists(
                        youTubeMusic.searchPlaylists(topic, YouTubeMusicPlaylistScope.COMMUNITY),
                        tasteStore.profile()
                    )
                    var chosen: YouTubeMusicCollection? = null
                    var chosenTracks: List<TrackResult> = emptyList()
                    for (candidate in playlistsFound.take(3)) {
                        val loaded = runCatching { loadPlaylistTrackResults(candidate.browseId) }
                            .getOrDefault(emptyList())
                        if (loaded.isNotEmpty()) {
                            chosen = candidate
                            chosenTracks = loaded
                            break
                        }
                    }
                    if (chosen == null || chosenTracks.isEmpty()) {
                        answer(
                            "No playable community playlist matched \u201C$topic\u201D.",
                            emptyList(),
                            said
                        )
                        return@launch
                    }
                    val hits = chosenTracks.map { track ->
                        AssistantHit(
                            title = track.title,
                            artist = track.artist,
                            provider = MusicProvider.YOUTUBE_MUSIC,
                            detail = "Community \u00b7 ${chosen.title}",
                            url = track.url
                        )
                    }
                    hub.play(hits.map { it.toQueueEntry() }, 0)
                    val curator = chosen.author.takeIf { it.isNotBlank() }?.let { " by $it" }.orEmpty()
                    answer(
                        "Playing community playlist \u201C${chosen.title}\u201D$curator (${hits.size} ${if (hits.size == 1) "song" else "songs"}).",
                        hits,
                        said
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    answer(
                        e.message ?: "YouTube Music could not be searched for community playlists.",
                        emptyList(),
                        said
                    )
                }
            }
            return
        }
        if (AssistantParser.isGenericPlayMusic(said)) {
            playFromTasteQuiz(said)
            return
        }
        val request = AssistantParser.parse(said)
        if (request == null) {
            answer("Say or type the song you would like to hear.", emptyList(), said)
            return
        }
        if (request.mood) {
            answerMoodRequest(request.query, said)
            return
        }
        _state.update {
            it.copy(
                assistant = it.assistant.copy(
                    thinking = true, input = "", question = said, reply = null, hits = emptyList()
                )
            )
        }
        viewModelScope.launch {
            val snapshot = _state.value
            val mine = AssistantLibrary.search(request, snapshot.pins, snapshot.playlists)
            // A request that named a place to look — "the xx on jellyfin" — is honoured and only
            // that catalogue is searched. A request that named none searches both: YouTube Music
            // always, and the listener's own server when it is connected.
            val wantJellyfin = request.provider == null || request.provider == MusicProvider.JELLYFIN
            val wantYouTube = request.provider == null || request.provider == MusicProvider.YOUTUBE_MUSIC
            val searchedJellyfin = jellyfin.connected && wantJellyfin
            val searchedYouTube = wantYouTube
            var failure: String? = null
            val found = buildList {
                if (searchedJellyfin) {
                    try {
                        var hits = withContext(Dispatchers.IO) { jellyfin.searchTracks(request.phrase) }
                        if (hits.isEmpty() && request.spoken.isNotBlank() &&
                            !request.spoken.equals(request.phrase, ignoreCase = true)
                        ) {
                            hits = withContext(Dispatchers.IO) { jellyfin.searchTracks(request.spoken) }
                        }
                        hits.mapTo(this) { track ->
                            AssistantHit(
                                title = track.title,
                                artist = track.artist,
                                provider = track.provider,
                                detail = track.provider.label,
                                url = track.url
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failure = e.message ?: "Your Jellyfin server could not be searched."
                    }
                }
                if (searchedYouTube) {
                    try {
                        var hits = youTubeMusic.searchTracks(request.phrase)
                        if (hits.isEmpty() && request.spoken.isNotBlank() &&
                            !request.spoken.equals(request.phrase, ignoreCase = true)
                        ) {
                            hits = youTubeMusic.searchTracks(request.spoken)
                        }
                        hits.mapTo(this) { track ->
                            AssistantHit(
                                title = track.title,
                                artist = track.artist,
                                provider = track.provider,
                                detail = track.provider.label,
                                url = track.url
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (failure == null) failure = e.message ?: "YouTube Music could not be searched."
                    }
                }
            }
            val searched = searchedJellyfin || searchedYouTube

            val merged = AssistantAnswer.merge(mine, found)
            val hits = TasteAskRanker.rankHits(merged, tasteStore.profile())
            val playing = AssistantAnswer.playable(hits)
            if (playing.isNotEmpty()) {
                hub.play(playing.map { it.toQueueEntry() }, 0)
            }
            // A search that failed after the library already answered is not worth interrupting
            // for; the songs are the answer.
            val spokenError = failure.takeIf { hits.isEmpty() }
            val sentence = AssistantAnswer.sentence(hits, searched = searched, error = spokenError)
            answer(sentence, hits, said)
        }
    }

    /** Plays one row of an answer, with the rest of the answer queued behind it. */
    fun playAssistantHit(hit: AssistantHit) {
        val hits = _state.value.assistant.hits
        val playable = AssistantAnswer.playable(hits)
        val index = playable.indexOfFirst { it.itemId != null && it.itemId == hit.itemId }
            .takeIf { it >= 0 } ?: playable.indexOfFirst { it.url == hit.url }
        if (playable.isEmpty() || index < 0) {
            hub.playEntry(hit.toQueueEntry())
            return
        }
        hub.play(playable.map { it.toQueueEntry() }, index)
    }

    /** Shows (and, when speech replies are on, says) one answer. */
    private fun answer(sentence: String, hits: List<AssistantHit>, question: String) {
        _state.update {
            it.copy(
                assistant = it.assistant.copy(
                    thinking = false,
                    listening = false,
                    partial = "",
                    reply = sentence,
                    hits = hits,
                    question = question
                )
            )
        }
        if (_state.value.assistant.speakReplies) _speech.tryEmit(AssistantAnswer.spoken(sentence))
    }

    // ----- Mood: how you feel in, music out -----

    // ----- the entry quiz -----

    /**
     * Opens the quiz.
     *
     * Nothing is written and no network call is made by opening it; the screen collects answers
     * locally and hands them over once, on Save. Opening it from the Mood tab is how someone who
     * skipped it at first run changes their mind later.
     */
    fun openTasteQuiz() {
        _state.update { it.copy(taste = it.taste.copy(open = true)) }
    }

    /**
     * Leaves the quiz without saving, as Back or "Not now" does.
     *
     * On a fresh install this still marks the questions answered — with nothing — because a
     * listener who declined has made a decision, and a quiz that reappears every launch until it
     * is filled in is a nag, not a question. [clearTasteQuiz] is how they come back to it.
     */
    fun closeTasteQuiz() {
        if (!tasteStore.completed) {
            tasteStore.markSeen()
        }
        _state.update {
            it.copy(
                taste = it.taste.copy(
                    completed = true,
                    profile = tasteStore.profile(),
                    answers = tasteStore.answers(),
                    open = false
                )
            )
        }
    }


    /**
     * Saves the quiz's answers and applies them to what is on screen.
     *
     * Saving is the only thing that touches storage, and it touches exactly one key in the mood
     * preferences file. The mix currently shown is not silently re-ranked — a list changing under
     * someone's finger is worse than a list that is one reading behind — so the new profile takes
     * effect on the next mix, and the message says so rather than leaving it to be noticed.
     */
    fun saveTasteQuiz(answers: TasteAnswers) {
        tasteStore.save(answers)
        val profile = tasteStore.profile()
        val summary = profile?.let(TasteQuiz::summary).orEmpty()
        _state.update {
            it.copy(
                taste = TasteUiState(
                    completed = true,
                    profile = profile,
                    summary = summary,
                    answers = answers,
                    open = false
                )
            )
        }
        notify(
            if (profile == null) {
                "Saved. With nothing picked, Ask results stay unchanged."
            } else {
                "Saved. This gently tilts Ask & location music: $summary"
            }
        )
    }

    /** Forgets the answers, so the quiz asks again and Ask results lose their tilt. */
    fun clearTasteQuiz() {
        tasteStore.clear()
        _state.update { it.copy(taste = TasteUiState()) }
        notify("Quiz answers cleared.")
    }

    /**
     * Resolves a spoken destination's mood (e.g. "church" -> worship music) to a YouTube Music
     * community playlist, tilted locally by the listener's saved Taste Quiz profile, and starts
     * playback immediately.
     */
    /**
     * Plays music directly from the listener's saved Taste Quiz answers (favorite artists, picked
     * genres, and energy preference) when they ask generically to "play music".
     */
    private fun playFromTasteQuiz(said: String) {
        val answers = tasteStore.answers()
        val profile = tasteStore.profile()
        val queries = TasteQuiz.buildTastePlayQueries(answers, profile)
        if (queries.isEmpty()) {
            val savedHits = _state.value.pins.map { pin ->
                AssistantHit(
                    title = pin.title,
                    artist = pin.artist,
                    provider = pin.provider,
                    detail = pin.place,
                    url = pin.url
                )
            }
            if (savedHits.isNotEmpty()) {
                val shuffled = savedHits.shuffled()
                hub.play(shuffled.map { it.toQueueEntry() }, 0)
                answer(
                    "Playing from your saved soundspots (${shuffled.size} songs). Fill out the Taste Quiz in Settings for personalized picks.",
                    shuffled,
                    said
                )
            } else {
                answer(
                    "Take the quick Taste Quiz in Settings (genres & favorite artists) so I know what music to play for you.",
                    emptyList(),
                    said
                )
            }
            return
        }
        _state.update {
            it.copy(
                assistant = it.assistant.copy(
                    thinking = true, input = "", question = said, reply = null, hits = emptyList()
                )
            )
        }
        viewModelScope.launch {
            val pickedQueries = queries.shuffled().take(3)
            val seen = HashSet<String>()
            val combined = ArrayList<AssistantHit>()
            var failure: String? = null
            for (q in pickedQueries) {
                if (jellyfin.connected) {
                    runCatching { withContext(Dispatchers.IO) { jellyfin.searchTracks(q) } }
                        .getOrDefault(emptyList())
                        .take(5)
                        .forEach { track ->
                            val key = track.url.ifBlank { "${track.title}|${track.artist}".lowercase() }
                            if (seen.add(key)) {
                                combined.add(
                                    AssistantHit(
                                        title = track.title,
                                        artist = track.artist,
                                        provider = MusicProvider.JELLYFIN,
                                        detail = "Taste Quiz · $q",
                                        url = track.url
                                    )
                                )
                            }
                        }
                }
                try {
                    val yt = withContext(Dispatchers.IO) { youTubeMusic.searchTracks(q) }
                    yt.take(6).forEach { track ->
                        val key = track.url.ifBlank { "${track.title}|${track.artist}".lowercase() }
                        if (seen.add(key)) {
                            combined.add(
                                AssistantHit(
                                    title = track.title,
                                    artist = track.artist,
                                    provider = MusicProvider.YOUTUBE_MUSIC,
                                    detail = "Taste Quiz · $q",
                                    url = track.url
                                )
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (failure == null) failure = e.message
                }
            }
            if (combined.isEmpty()) {
                answer(
                    failure ?: "Couldn't find playable songs for your Taste Quiz right now.",
                    emptyList(),
                    said
                )
                return@launch
            }
            val ranked = TasteAskRanker.rankHits(combined.shuffled(), profile)
            hub.play(ranked.map { it.toQueueEntry() }, 0)
            answer(
                "Playing from your Taste Quiz.",
                ranked,
                said
            )
        }
    }

    private fun playLocationMoodCommunityPlaylist(
        suggestion: mob5824.soundtrail.app.assistant.LocationMoodSuggestion,
        question: String
    ) {
        _state.update {
            it.copy(
                assistant = it.assistant.copy(
                    thinking = true,
                    input = "",
                    question = question,
                    reply = null,
                    hits = emptyList()
                )
            )
        }
        viewModelScope.launch {
            try {
                val queries = listOf(suggestion.playlistQuery) + suggestion.fallbackQueries
                val taste = tasteStore.profile()
                var chosen: YouTubeMusicCollection? = null
                var chosenTracks: List<TrackResult> = emptyList()
                for (query in queries) {
                    val playlistsFound = TasteAskRanker.rankCommunityPlaylists(
                        youTubeMusic.searchPlaylists(query, YouTubeMusicPlaylistScope.COMMUNITY),
                        taste
                    )
                    for (candidate in playlistsFound.take(3)) {
                        val loaded = runCatching { loadPlaylistTrackResults(candidate.browseId) }
                            .getOrDefault(emptyList())
                        if (loaded.isNotEmpty()) {
                            chosen = candidate
                            chosenTracks = loaded
                            break
                        }
                    }
                    if (chosen != null) break
                }
                if (chosen == null || chosenTracks.isEmpty()) {
                    answer(
                        "No playable ${suggestion.moodLabel} community playlist was found for ${suggestion.destination}.",
                        emptyList(),
                        question
                    )
                    return@launch
                }
                val hits = chosenTracks.map { track ->
                    AssistantHit(
                        title = track.title,
                        artist = track.artist,
                        provider = MusicProvider.YOUTUBE_MUSIC,
                        detail = "Community \u00b7 ${chosen.title}",
                        url = track.url
                    )
                }
                hub.play(hits.map { it.toQueueEntry() }, 0)
                val unit = if (hits.size == 1) "song" else "songs"
                answer(
                    "Heading to ${suggestion.destination} — playing ${suggestion.moodLabel} from \u201C${chosen.title}\u201D (${hits.size} $unit).",
                    hits,
                    question
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                answer(
                    e.message ?: "YouTube Music could not be searched for ${suggestion.moodLabel}.",
                    emptyList(),
                    question
                )
            }
        }
    }

    /**
     * Answers a mood-style Ask request (e.g. "play something calm") on-device using the listener's
     * saved Taste Quiz profile, falling back to YouTube Music community playlists when the local
     * library has no matching tracks.
     */
    private fun answerMoodRequest(moodText: String, question: String) {
        _state.update {
            it.copy(
                assistant = it.assistant.copy(
                    thinking = true,
                    input = "",
                    question = question,
                    reply = null,
                    hits = emptyList()
                )
            )
        }
        viewModelScope.launch {
            val profile = MoodEngine.analyze(moodText, moodContext())
            val taste = tasteStore.profile()
            val mix = MoodMixer.build(profile, moodCandidates(), limit = 16, taste = taste)
            val libraryHits = mix.mapNotNull { track ->
                val url = track.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                AssistantHit(
                    title = track.title,
                    artist = track.artist,
                    provider = track.provider,
                    detail = "${profile.label} \u00b7 ${track.origin}",
                    itemId = track.key,
                    url = url
                )
            }
            if (libraryHits.isNotEmpty()) {
                hub.play(libraryHits.map { it.toQueueEntry() }, 0)
                val unit = if (libraryHits.size == 1) "song" else "songs"
                answer(
                    "Playing a ${profile.label.lowercase()} mix from your library (${libraryHits.size} $unit).",
                    libraryHits,
                    question
                )
                return@launch
            }
            try {
                val queries = profile.searchTerms.ifEmpty { listOf("${profile.label} music") }
                var chosen: YouTubeMusicCollection? = null
                var chosenTracks: List<TrackResult> = emptyList()
                for (query in queries) {
                    val playlistsFound = TasteAskRanker.rankCommunityPlaylists(
                        youTubeMusic.searchPlaylists(query, YouTubeMusicPlaylistScope.COMMUNITY),
                        taste
                    )
                    for (candidate in playlistsFound.take(3)) {
                        val loaded = runCatching { loadPlaylistTrackResults(candidate.browseId) }
                            .getOrDefault(emptyList())
                        if (loaded.isNotEmpty()) {
                            chosen = candidate
                            chosenTracks = loaded
                            break
                        }
                    }
                    if (chosen != null) break
                }
                if (chosen == null || chosenTracks.isEmpty()) {
                    answer(
                        "No ${profile.label.lowercase()} songs were found in your library or community playlists.",
                        emptyList(),
                        question
                    )
                    return@launch
                }
                val hits = chosenTracks.map { track ->
                    AssistantHit(
                        title = track.title,
                        artist = track.artist,
                        provider = MusicProvider.YOUTUBE_MUSIC,
                        detail = "Community \u00b7 ${chosen.title}",
                        url = track.url
                    )
                }
                hub.play(hits.map { it.toQueueEntry() }, 0)
                val unit = if (hits.size == 1) "song" else "songs"
                answer(
                    "Playing ${profile.label.lowercase()} community playlist \u201C${chosen.title}\u201D (${hits.size} $unit).",
                    hits,
                    question
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                answer(
                    e.message ?: "Could not search community playlists for that mood.",
                    emptyList(),
                    question
                )
            }
        }
    }

    /** Every song in the local library that on-device mood Ask requests can choose from. */
    private fun moodCandidates(): List<MoodCandidate> {
        val seen = HashSet<String>()
        val candidates = mutableListOf<MoodCandidate>()
        fun add(id: String, title: String, artist: String, url: String?, origin: String, createdAt: Long) {
            if (title.isBlank()) return
            val cacheKey = url ?: "text:" + MoodEngine.normalize("$title $artist")
            if (!seen.add(cacheKey)) return
            candidates += MoodCandidate(
                id = id,
                title = title,
                artist = artist,
                url = url,
                provider = url?.let { MusicLinkParser.parse(it)?.provider },
                origin = origin,
                createdAt = createdAt
            )
        }
        _state.value.pins.forEach { pin ->
            add(pin.id, pin.title, pin.artist, pin.url, "Pin", pin.createdAt)
        }
        _state.value.playlists.forEach { playlist ->
            playlist.items.forEach { item ->
                add(item.id, item.title, item.artist, item.url, playlist.name, item.createdAt)
            }
        }
        return candidates
    }

    /** Time of day and (when the watch is on) motion, for the mood engine's gentle tilts. */
    private fun moodContext(): MoodContext {
        val watch = LocationWatchService.status.value
        return MoodContext(
            hourOfDay = runCatching { java.time.LocalTime.now().hour }.getOrNull(),
            motion = if (watch.running) watch.motion.label else null,
            energyHint = null
        )
    }

    /** A link to the item in Jellyfin's own web client, for sharing with people on that server. */
    fun jellyfinWebUrl(link: MusicLink): String? {
        val itemId = JellyfinRef.itemId(link.url) ?: return null
        if (!jellyfin.connected) return null
        return JellyfinRef.webUrl(jellyfin.serverUrl, itemId)
    }

    /** The server's own web interface, for opening in a browser. */
    fun jellyfinServerUrl(): String = jellyfin.serverUrl

    /**
     * Searches the selected catalogue: YouTube Music (public, no sign-in) or the listener's own
     * Jellyfin server, asking for whatever filter is selected — songs, artists or albums.
     *
     * Both providers are asked for the same thing and answer differently, and the difference is
     * kept instead of flattened:
     *
     * - **YouTube Music** answers every filter with songs. Its artist and album searches are
     *   widened to the songs inside them, because this app has no signed-in session to open a
     *   YouTube Music page with, and an unplayable row would be a dead end.
     * - **Jellyfin** answers a song search with audio, and an artist or album search with the
     *   library's own collection objects. Those land in [AppState.searchCollections] so the UI can
     *   offer "open on the server" rather than a play button that would fail.
     */
    /** Searches YouTube Music songs for the pin editor's live dropdown, independent of the Search tab. */
    suspend fun searchYouTubeSongs(query: String): List<TrackResult> =
        youTubeMusic.searchTracks(query)

    /** Searches YouTube Music albums for the pin editor's live dropdown. */
    suspend fun searchYouTubeAlbums(query: String): List<YouTubeMusicCollection> =
        youTubeMusic.searchAlbums(query)

    /** Searches YouTube Music playlists (community + featured) for the pin editor's live dropdown. */
    suspend fun searchYouTubePinPlaylists(query: String): List<YouTubeMusicCollection> =
        youTubeMusic.searchPlaylists(query, YouTubeMusicPlaylistScope.ALL)

    /** Loads playable tracks for a YouTube Music album picked inside the pin editor. */
    suspend fun loadYouTubeAlbumTracks(collection: YouTubeMusicCollection): List<TrackResult> =
        youTubeMusic.albumTracks(collection.browseId, fallbackArtist = collection.author).mapNotNull { row ->
            val link = YouTubeMusicRef.link(row.videoId) ?: return@mapNotNull null
            TrackResult(
                title = row.title,
                artist = row.artist.ifBlank { collection.author },
                url = link.url,
                provider = MusicProvider.YOUTUBE_MUSIC,
                durationMs = row.durationMs
            )
        }

    /** Loads playable tracks for a YouTube Music playlist picked inside the pin editor. */
    suspend fun loadYouTubePlaylistTracks(collection: YouTubeMusicCollection): List<TrackResult> =
        youTubeMusic.playlistTracks(collection.browseId).mapNotNull { row ->
            val link = YouTubeMusicRef.link(row.videoId) ?: return@mapNotNull null
            TrackResult(
                title = row.title,
                artist = row.artist,
                url = link.url,
                provider = MusicProvider.YOUTUBE_MUSIC,
                durationMs = row.durationMs
            )
        }

    /** Resolves a street address or place name for the pin editor via OpenStreetMap geocoding. */
    suspend fun searchAddresses(query: String, allowFallback: Boolean): List<AddressMatch> =
        AddressGeocoder.search(query, allowFallback = allowFallback)

    fun search(query: String) {
        if (_state.value.searching) return
        val filter = _state.value.searchFilter
        if (query.isBlank()) {
            _state.update { it.copy(results = emptyList(), searchCollections = emptyList(), searchError = null) }
            return
        }
        val provider = _state.value.searchProvider
        if (provider == MusicProvider.JELLYFIN && !jellyfin.connected) {
            _state.update {
                it.copy(
                    results = emptyList(),
                    searchCollections = emptyList(),
                    searchError = "Connect your Jellyfin server in Settings to search its library."
                )
            }
            return
        }
        _state.update {
            it.copy(searching = true, results = emptyList(), searchCollections = emptyList(), searchError = null)
        }
        recordAppMetric(AppMetricKey.SEARCHES_RUN)
        viewModelScope.launch {
            try {
                when (provider) {
                    MusicProvider.JELLYFIN -> {
                        val found = withContext(Dispatchers.IO) { jellyfin.search(query, filter) }
                        _state.update {
                            it.copy(results = found.tracks, searchCollections = found.collections)
                        }
                    }
                    MusicProvider.YOUTUBE_MUSIC -> {
                        val tracks = youTubeMusic.search(query, filter)
                        _state.update { it.copy(results = tracks) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(searchError = e.message ?: "Search is unavailable.") }
            } finally {
                _state.update {
                    it.copy(searching = false, jellyfinConnected = jellyfin.connected)
                }
            }
        }
    }

    fun setSearchProvider(provider: MusicProvider) {
        appSettings.searchProvider = provider
        _state.update {
            it.copy(
                searchProvider = provider,
                results = emptyList(),
                searchCollections = emptyList(),
                searchError = null
            )
        }
    }

    /**
     * Chooses what search is asking for. Clearing the old answer is deliberate: a list of songs
     * left on screen under a chip that says "Albums" would be a lie about what was searched.
     */
    fun setSearchFilter(filter: MusicSearchFilter) {
        _state.update {
            it.copy(
                searchFilter = filter,
                results = emptyList(),
                searchCollections = emptyList(),
                searchError = null
            )
        }
    }

    /**
     * Opens an artist or album a Jellyfin search turned up.
     *
     * The server's own view of the collection is opened in a browser, because that is where its
     * contents can be browsed; the app does not invent a track list out of a search result.
     */
    fun openJellyfinCollection(collection: JellyfinCollection) {
        val link = JellyfinRef.link(collection.id)
        val url = link?.let { jellyfinWebUrl(it) }
        if (url == null || !apps.openWeb(url)) {
            notify("No browser found to open ${collection.title} on your server.")
        }
    }

    // ----- YouTube Music community & public playlists: search, preview, play, and save -----

    fun setPlaylistQuery(query: String) {
        _state.update { it.copy(playlistQuery = query.take(200)) }
    }

    fun setPlaylistScope(scope: YouTubeMusicPlaylistScope) {
        val current = _state.value
        if (current.playlistScope == scope) return
        _state.update {
            it.copy(
                playlistScope = scope,
                playlistResults = emptyList(),
                playlistSearchError = null
            )
        }
        if (current.playlistHasSearched && current.playlistQuery.isNotBlank() && !current.playlistSearching) {
            searchYouTubePlaylists(current.playlistQuery, scope)
        }
    }

    /**
     * Finds public YouTube Music playlists by keyword (or pasted playlist ID/link), defaulting to
     * listener-curated community playlists ([YouTubeMusicPlaylistScope.COMMUNITY]).
     *
     * This searches a public catalogue only: the InnerTube layer sends no credentials, so a
     * private or sign-in-only playlist never appears. Results can be played straight away,
     * previewed track by track, or saved as a local snapshot.
     */
    fun searchYouTubePlaylists(
        query: String = _state.value.playlistQuery,
        scope: YouTubeMusicPlaylistScope = _state.value.playlistScope
    ) {
        if (_state.value.playlistSearching) return
        val clean = query.trim().take(200)
        if (clean.isEmpty()) {
            _state.update {
                it.copy(
                    playlistQuery = "",
                    playlistHasSearched = false,
                    playlistResults = emptyList(),
                    playlistSearchError = null
                )
            }
            return
        }
        _state.update {
            it.copy(
                playlistQuery = clean,
                playlistScope = scope,
                playlistSearching = true,
                playlistHasSearched = true,
                playlistResults = emptyList(),
                playlistSearchError = null
            )
        }
        viewModelScope.launch {
            try {
                val found = youTubeMusic.searchPlaylists(clean, scope)
                _state.update { it.copy(playlistResults = found) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        playlistSearchError = e.message
                            ?: "YouTube Music could not be searched for community playlists."
                    )
                }
            } finally {
                _state.update { it.copy(playlistSearching = false) }
            }
        }
    }

    fun clearYouTubePlaylistSearch() {
        _state.update {
            it.copy(
                playlistQuery = "",
                playlistHasSearched = false,
                playlistResults = emptyList(),
                playlistSearchError = null,
                playlistImporting = null,
                previewPlaylist = null,
                previewPlaylistTracks = emptyList(),
                previewPlaylistLoading = false,
                previewPlaylistError = null
            )
        }
    }

    /** Opens a community playlist's track list so songs can be browsed, played, or pinned. */
    fun openYouTubePlaylistPreview(collection: YouTubeMusicCollection) {
        val current = _state.value
        if (current.previewPlaylist?.browseId == collection.browseId &&
            (current.previewPlaylistLoading || current.previewPlaylistTracks.isNotEmpty())
        ) {
            return
        }
        _state.update {
            it.copy(
                previewPlaylist = collection,
                previewPlaylistTracks = emptyList(),
                previewPlaylistLoading = true,
                previewPlaylistError = null
            )
        }
        viewModelScope.launch {
            try {
                val tracks = loadPlaylistTrackResults(collection.browseId)
                _state.update { state ->
                    if (state.previewPlaylist?.browseId != collection.browseId) state
                    else state.copy(
                        previewPlaylistTracks = tracks,
                        previewPlaylistError = if (tracks.isEmpty()) {
                            "Nothing in \u201C${collection.title}\u201D can be played here."
                        } else null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { state ->
                    if (state.previewPlaylist?.browseId != collection.browseId) state
                    else state.copy(
                        previewPlaylistError = e.message
                            ?: "Could not load tracks for \u201C${collection.title}\u201D."
                    )
                }
            } finally {
                _state.update { state ->
                    if (state.previewPlaylist?.browseId != collection.browseId) state
                    else state.copy(previewPlaylistLoading = false)
                }
            }
        }
    }

    fun closeYouTubePlaylistPreview() {
        _state.update {
            it.copy(
                previewPlaylist = null,
                previewPlaylistTracks = emptyList(),
                previewPlaylistLoading = false,
                previewPlaylistError = null
            )
        }
    }

    /**
     * Queues and plays a community playlist directly in Soundtrail's unified player without
     * requiring the listener to save a copy to Lists first.
     */
    fun playYouTubePlaylist(collection: YouTubeMusicCollection, startIndex: Int = 0) {
        if (_state.value.playlistPlaying == collection.browseId) return
        _state.update { it.copy(playlistPlaying = collection.browseId) }
        viewModelScope.launch {
            try {
                val tracks = reuseOrLoadPlaylistTracks(collection.browseId)
                if (tracks.isEmpty()) {
                    notify("Nothing in \u201C${collection.title}\u201D can be played here.")
                    return@launch
                }
                val entries = tracks.map { track ->
                    QueueEntry(
                        mediaId = LibraryMedia.song(track.url),
                        title = track.title,
                        artist = track.artist,
                        detail = collection.title,
                        provider = MusicProvider.YOUTUBE_MUSIC,
                        url = track.url
                    )
                }
                val safeIndex = startIndex.coerceIn(0, entries.lastIndex)
                hub.play(entries, safeIndex)
                recordAppMetric(AppMetricKey.COMMUNITY_PLAYLISTS_USED)
                notify(
                    "Playing \u201C${collection.title}\u201D (${entries.size} ${if (entries.size == 1) "song" else "songs"})."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notify(e.message ?: "That community playlist could not be played.")
            } finally {
                _state.update { state ->
                    if (state.playlistPlaying == collection.browseId) state.copy(playlistPlaying = null)
                    else state
                }
            }
        }
    }

    private suspend fun reuseOrLoadPlaylistTracks(browseId: String): List<TrackResult> {
        val current = _state.value
        if (current.previewPlaylist?.browseId == browseId && current.previewPlaylistTracks.isNotEmpty()) {
            return current.previewPlaylistTracks
        }
        return loadPlaylistTrackResults(browseId)
    }

    private suspend fun loadPlaylistTrackResults(browseId: String): List<TrackResult> =
        youTubeMusic.playlistTracks(browseId).mapNotNull { track ->
            val link = YouTubeMusicRef.link(track.videoId) ?: return@mapNotNull null
            TrackResult(
                title = track.title,
                artist = track.artist.ifBlank { "Unknown artist" },
                url = link.url,
                provider = MusicProvider.YOUTUBE_MUSIC,
                durationMs = track.durationMs
            )
        }.distinctBy { it.url }

    /**
     * Imports the songs of one YouTube Music playlist into a playlist of the app's own — optionally
     * linking it to [rawPlace] (for "On my way", pin arrival prompts, and automations) or merging
     * additively into an existing playlist [targetPlaylistId].
     *
     * The import is additive and repeatable: [PlaylistImporter] derives each row's id from its
     * link, so importing the same playlist twice adds only what is new, and songs the listener
     * added by hand — including ones with attached audio — are never rewritten or removed.
     *
     * Every imported row is an ordinary `ytmusic:track:` reference, so it plays through the same
     * resolver as a search result and syncs as an encrypted song link. The source playlist itself
     * is not followed: later changes to it are not mirrored, which is why the app says so when the
     * import finishes rather than implying a subscription.
     */
    fun importYouTubePlaylist(
        collection: YouTubeMusicCollection,
        rawPlace: String = "",
        targetPlaylistId: String? = null
    ) {
        if (rejectMutationWhileSyncing()) return
        if (_state.value.playlistImporting != null) return
        val cleanPlace = rawPlace.trim().take(80)
        _state.update { it.copy(playlistImporting = collection.browseId) }
        viewModelScope.launch {
            try {
                val sources = reuseOrLoadPlaylistTracks(collection.browseId).map {
                    ImportTrack(
                        title = it.title,
                        artist = it.artist,
                        link = it.url,
                        durationMs = it.durationMs
                    )
                }
                if (PlaylistImporter.rows(sources).isEmpty) {
                    notify("Nothing in \u201C${collection.title}\u201D can be played here.")
                    return@launch
                }
                val current = _state.value.playlists
                val existing = if (targetPlaylistId != null) {
                    val found = current.firstOrNull { it.id == targetPlaylistId }
                    if (found == null) {
                        notify("That playlist no longer exists.")
                        return@launch
                    }
                    found
                } else {
                    current.firstOrNull {
                        it.name.equals(collection.title.trim(), ignoreCase = true)
                    }
                }
                val name = existing?.name ?: PlaylistImporter.importedName(
                    collection.title, MusicProvider.YOUTUBE_MUSIC, current
                )
                val resolvedPlace = when {
                    cleanPlace.isNotEmpty() -> cleanPlace
                    existing != null -> existing.place
                    else -> ""
                }
                val playlist = existing ?: Playlist(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    items = emptyList(),
                    createdAt = System.currentTimeMillis(),
                    place = resolvedPlace
                )
                // Merge against what the playlist already holds, so a second import of the same
                // source adds only the songs that are new to it.
                val merged = PlaylistImporter.rows(sources, existing = playlist.items)
                val filled = playlist.copy(
                    items = playlist.items + merged.items,
                    place = resolvedPlace
                )
                val updated = if (existing == null) current + filled
                else current.map { if (it.id == filled.id) filled else it }
                playlists.replaceAll(updated)
                _state.update { it.copy(playlists = updated) }
                hub.notifyLibraryChanged()
                recordCloudSyncChanges()
                val added = merged.items.size
                recordAppMetric(AppMetricKey.COMMUNITY_PLAYLISTS_USED)
                val placeChanged = existing != null && cleanPlace.isNotEmpty() && existing.place != cleanPlace
                val placeNote = if (cleanPlace.isNotEmpty()) " (linked to $cleanPlace)" else ""
                notify(
                    when {
                        added == 0 && placeChanged ->
                            "\u201C$name\u201D already had every song and is now linked to $cleanPlace."
                        added == 0 ->
                            "\u201C$name\u201D already has every song in \u201C${collection.title}\u201D."
                        added == 1 ->
                            "Added 1 song from \u201C${collection.title}\u201D to $name$placeNote."
                        else ->
                            "Added $added songs from \u201C${collection.title}\u201D to $name$placeNote. " +
                                "Later changes to the YouTube playlist are not mirrored."
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notify(e.message ?: "That YouTube Music playlist could not be imported.")
            } finally {
                _state.update { it.copy(playlistImporting = null) }
            }
        }
    }

    private fun rejectMutationWhileSyncing(): Boolean {
        val current = _state.value
        when {
            current.syncBusy -> notify("Wait for cloud sync to finish before editing synced items.")
            current.offlineAudioBusy -> notify("Wait for offline storage management to finish first.")
            current.backupBusy -> notify("Wait for the current backup operation to finish.")
            else -> return false
        }
        return true
    }

    // ----- Playlists -----

    fun createPlaylist(rawName: String, rawPlace: String = "") {
        if (rejectMutationWhileSyncing()) return
        val name = rawName.trim().take(80)
        val place = rawPlace.trim().take(80)
        val current = _state.value.playlists
        when {
            name.isEmpty() -> notify("Give the playlist a name first.")
            current.any { it.name.equals(name, ignoreCase = true) } ->
                notify("A playlist called \"$name\" already exists.")
            else -> {
                val playlist = Playlist(
                    id = UUID.randomUUID().toString(), name = name,
                    items = emptyList(), createdAt = System.currentTimeMillis(),
                    place = place
                )
                val updated = (current + playlist).sortedBy { it.createdAt }
                playlists.replaceAll(updated)
                _state.update { it.copy(playlists = updated) }
                recordCloudSyncChanges()
                notify(
                    if (place.isNotBlank()) "Playlist \"$name\" created for $place."
                    else "Playlist \"$name\" created."
                )
            }
        }
    }

    fun setPlaylistPlace(playlistId: String, rawPlace: String) {
        if (rejectMutationWhileSyncing()) return
        val place = rawPlace.trim().take(80)
        val current = _state.value.playlists
        val target = current.firstOrNull { it.id == playlistId } ?: return
        if (target.place == place) return
        val updated = current.map {
            if (it.id == playlistId) it.copy(place = place) else it
        }
        playlists.replaceAll(updated)
        _state.update { it.copy(playlists = updated) }
        recordCloudSyncChanges()
        notify(
            if (place.isNotBlank()) "${target.name} linked to $place."
            else "Cleared place for ${target.name}."
        )
    }

    fun playPlaylist(playlistId: String) {
        val playlist = _state.value.playlists.firstOrNull { it.id == playlistId } ?: return
        val first = playlist.items.firstOrNull { !it.url.isNullOrBlank() || !it.localFile.isNullOrBlank() }
        if (first == null) {
            notify("${playlist.name} has no playable songs yet.")
            return
        }
        hub.playPlaylistItem(first, playlist.items, playlist.name)
    }

    fun deletePlaylist(id: String) {
        if (rejectMutationWhileSyncing()) return
        val currentPlaylists = _state.value.playlists
        // Imported audio belongs to the song; it leaves with the playlist.
        currentPlaylists.firstOrNull { it.id == id }?.items
            ?.forEach { item -> item.localFile?.let(files::delete) }
        val updatedPlaylists = currentPlaylists.filterNot { it.id == id }
        playlists.replaceAll(updatedPlaylists)

        // Rules pointing at a deleted playlist would never fire again.
        val currentRules = _state.value.automations
        val updatedRules = currentRules.filterNot { it.playlistId == id }
        automations.replaceAll(updatedRules)
        _state.update { it.copy(playlists = updatedPlaylists, automations = updatedRules) }
        refreshOfflineAudioState()
        recordCloudSyncChanges()
        notify("Playlist removed.")
    }

    /**
     * Adds a song to a playlist. All music now plays directly in-app, so no external search URL is returned.
     */
    fun addToPlaylist(playlistId: String, rawTitle: String, rawArtist: String, rawUrl: String) {
        if (rejectMutationWhileSyncing()) return
        val title = rawTitle.trim().take(120)
        val artist = rawArtist.trim().take(120)
        val link = rawUrl.trim().takeIf(String::isNotBlank)?.let(MusicLinkParser::fromText)
        val current = _state.value.playlists
        val playlist = current.firstOrNull { it.id == playlistId }
        when {
            title.isEmpty() -> { notify("Add a song title first."); return }
            playlist == null -> { notify("That playlist no longer exists."); return }
            rawUrl.trim().isNotBlank() && link == null -> {
                notify("That link is not a song this app can play. Leave it empty, or pick a song from your Jellyfin server.")
                return
            }
        }
        val item = PlaylistItem(
            id = UUID.randomUUID().toString(), title = title, artist = artist,
            url = link?.url, provider = link?.provider, createdAt = System.currentTimeMillis()
        )
        val updated = current.map {
            if (it.id == playlistId) it.copy(items = it.items + item) else it
        }
        playlists.replaceAll(updated)
        _state.update { it.copy(playlists = updated) }
        recordCloudSyncChanges()
        notify("Added \"$title\" to ${playlist.name}. It will play directly in Soundtrail.")
    }

    /** Adds the currently playing track from the Now Playing screen into [playlistId]. */
    fun addCurrentSongToPlaylist(playlistId: String) {
        val track = currentTrackForQuickPin()
        if (track == null || track.first.isBlank()) {
            notify("Nothing is playing right now.")
            return
        }
        addToPlaylist(playlistId, track.first, track.second, track.third)
    }

    fun removePlaylistItem(playlistId: String, itemId: String) {
        if (rejectMutationWhileSyncing()) return
        val current = _state.value.playlists
        val playlist = current.firstOrNull { it.id == playlistId }
        playlist?.items?.firstOrNull { it.id == itemId }?.localFile?.let(files::delete)
        if (playlist != null) {
            val updated = current.map {
                if (it.id == playlistId) {
                    it.copy(items = it.items.filterNot { item -> item.id == itemId })
                } else it
            }
            playlists.replaceAll(updated)
            _state.update { it.copy(playlists = updated) }
        }
        refreshOfflineAudioState()
        recordCloudSyncChanges()
        notify("Song removed.")
    }

    /** Downloads only the selected Jellyfin server item the signed-in user is permitted to access. */
    fun downloadJellyfinOffline(playlistId: String, itemId: String) {
        if (rejectMutationWhileSyncing()) return
        val key = "$playlistId:$itemId"
        if (_state.value.jellyfinDownloads.containsKey(key)) return
        if (!jellyfin.connected) {
            notify("Connect your Jellyfin server before downloading offline.")
            return
        }
        val item = playlists.find(playlistId)?.items?.firstOrNull { it.id == itemId }
        if (item == null) {
            notify("That playlist song no longer exists.")
            return
        }
        if (item.localFile?.let(files::exists) == true) {
            notify("That song is already available offline on this device.")
            return
        }
        val serverItemId = item.url?.let(JellyfinRef::itemId)
        if (serverItemId == null) {
            notify("Offline download is available for tracks added from your Jellyfin library.")
            return
        }
        _state.update {
            it.copy(jellyfinDownloads = it.jellyfinDownloads + (key to JellyfinDownloadProgress(0L, 0L)))
        }
        viewModelScope.launch {
            var temp: java.io.File? = null
            var downloadedName: String? = null
            var attached = false
            try {
                val staging = withContext(Dispatchers.IO) { files.newDownloadTemp() }
                temp = staging
                val info = jellyfin.downloadAudio(serverItemId, staging) { received, total ->
                    _state.update {
                        it.copy(jellyfinDownloads = it.jellyfinDownloads + (key to JellyfinDownloadProgress(received, total)))
                    }
                }
                downloadedName = withContext(Dispatchers.IO) {
                    files.finishDownload(staging, info.contentType, info.filename)
                } ?: throw IllegalStateException("Couldn't save that audio file to this device.")
                val latest = playlists.find(playlistId)?.items?.firstOrNull { it.id == itemId }
                if (latest == null) throw IllegalStateException("That playlist song was removed during the download.")
                attached = playlists.replaceItem(playlistId, itemId, latest.copy(localFile = downloadedName))
                if (!attached) throw IllegalStateException("Couldn't attach the downloaded file to its song.")
                refreshOfflineAudioState()
                val mebibytes = info.bytes / (1024L * 1024L)
                notify("${item.title} downloaded for offline playback from your Jellyfin server (${mebibytes} MiB).")
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(jellyfinConnected = jellyfin.connected) }
                notify(e.message ?: "Jellyfin offline download failed.")
            } finally {
                temp?.let(files::discardDownloadTemp)
                if (!attached) downloadedName?.let(files::delete)
                _state.update { it.copy(jellyfinDownloads = it.jellyfinDownloads - key) }
            }
        }
    }

    /** Attaches a user-picked audio file (their own download/import) to a playlist song. */
    fun attachLocalAudio(uri: Uri, playlistId: String, itemId: String) {
        if (rejectOfflineAudioManagement()) return
        _state.update { it.copy(offlineAudioBusy = true) }
        viewModelScope.launch {
            try {
                val name = withContext(Dispatchers.IO) { files.importAudio(uri) }
                if (name == null) {
                    notify("Couldn't read that audio file.")
                    return@launch
                }
                val item = playlists.find(playlistId)?.items?.firstOrNull { it.id == itemId }
                if (item == null) {
                    files.delete(name)
                    notify("That song no longer exists.")
                    return@launch
                }
                val replaced = playlists.replaceItem(playlistId, itemId, item.copy(localFile = name))
                if (replaced) item.localFile?.takeIf { it != name }?.let(files::delete) else files.delete(name)
                refreshOfflineAudioState()
                notify(if (replaced) "Audio attached — \"${item.title}\" now plays from this device." else "Couldn't attach the audio file.")
            } catch (e: Exception) {
                notify(e.message ?: "Couldn't attach that audio file.")
            } finally {
                _state.update { it.copy(offlineAudioBusy = false) }
            }
        }
    }

    fun removeOfflineAudio(playlistId: String, itemId: String) {
        if (rejectMutationWhileSyncing()) return
        val item = playlists.find(playlistId)?.items?.firstOrNull { it.id == itemId }
        val localFile = item?.localFile
        if (item == null || localFile == null) {
            notify("That song has no offline copy to remove.")
            return
        }
        if ("$playlistId:$itemId" in _state.value.jellyfinDownloads) {
            notify("Wait for the download to finish before removing its offline copy.")
            return
        }
        files.delete(localFile)
        playlists.replaceItem(playlistId, itemId, item.copy(localFile = null))
        refreshOfflineAudioState()
        notify("Offline copy removed. The song stays in your playlist.")
    }

    fun removeStoredOfflineAudio(fileName: String) {
        if (rejectOfflineAudioManagement()) return
        if (_state.value.offlineAudioFiles.none { it.fileName == fileName }) {
            notify("That offline audio file is no longer available.")
            refreshOfflineAudioState()
            return
        }
        _state.update { it.copy(offlineAudioBusy = true) }
        viewModelScope.launch {
            try {
                val removed = withContext(Dispatchers.IO) { files.removeStoredFile(fileName) }
                if (!removed) {
                    notify("Couldn't remove that offline audio file.")
                    return@launch
                }
                val current = playlists.all()
                val updated = current.map { playlist ->
                    playlist.copy(items = playlist.items.map { item ->
                        if (item.localFile == fileName) item.copy(localFile = null) else item
                    })
                }
                if (updated != current) playlists.replaceAll(updated)
                refreshOfflineAudioState()
                notify("Offline audio removed. Any playlist song stays in your library.")
            } catch (_: Exception) {
                notify("Couldn't remove that offline audio file.")
            } finally {
                _state.update { it.copy(offlineAudioBusy = false) }
            }
        }
    }

    fun clearAllOfflineAudio() {
        if (rejectOfflineAudioManagement()) return
        val currentFiles = files.listStoredAudio()
        if (currentFiles.isEmpty()) {
            refreshOfflineAudioState()
            notify("There is no offline audio to remove.")
            return
        }
        _state.update { it.copy(offlineAudioBusy = true) }
        viewModelScope.launch {
            try {
                val removedNames = withContext(Dispatchers.IO) {
                    currentFiles.filter { files.removeStoredFile(it.name) }.mapTo(HashSet()) { it.name }
                }
                val current = playlists.all()
                val updated = current.map { playlist ->
                    playlist.copy(items = playlist.items.map { item ->
                        if (item.localFile in removedNames) item.copy(localFile = null) else item
                    })
                }
                if (updated != current) playlists.replaceAll(updated)
                refreshOfflineAudioState()
                val stillPresent = currentFiles.size - removedNames.size
                if (stillPresent == 0) notify("Removed ${removedNames.size} offline audio files. Playlist songs remain.")
                else notify("Removed ${removedNames.size} files; $stillPresent could not be deleted. Try again.")
            } catch (_: Exception) {
                notify("Couldn't clear offline audio. Try again.")
            } finally {
                _state.update { it.copy(offlineAudioBusy = false) }
            }
        }
    }

    private fun rejectOfflineAudioManagement(): Boolean {
        val current = _state.value
        when {
            current.syncBusy || current.backupBusy -> notify("Wait for the current sync or backup to finish.")
            current.offlineAudioBusy -> notify("Offline audio is already being managed.")
            current.jellyfinDownloads.isNotEmpty() ->
                notify("Wait for audio downloads to finish before managing offline storage.")
            else -> return false
        }
        return true
    }

    // ----- Automations -----

    fun saveAutomation(rule: AutomationRule): Boolean {
        if (rejectMutationWhileSyncing()) return false
        val name = rule.name.trim()
        when {
            name.isEmpty() -> { notify("Name this automation first."); return false }
            _state.value.playlists.none { it.id == rule.playlistId } -> {
                notify("Pick a playlist that still exists."); return false
            }
            !rule.hasCondition -> { notify("Set a place, Home, a motion, or a time window."); return false }
            rule.onlyAtHome && _state.value.homePlace == null -> {
                notify("Set your Home location first before saving an \"Only at Home\" automation.")
                return false
            }
            rule.place != null && (rule.radiusMeters < 20.0 || rule.radiusMeters > 2000.0) -> {
                notify("Trigger radius must be 20–2000 meters."); return false
            }
            (rule.fromMinute == null) != (rule.toMinute == null) -> {
                notify("Fill both time fields, or leave both empty."); return false
            }
        }
        val saved = rule.copy(name = name.take(80))
        val updated = _state.value.automations.filterNot { it.id == saved.id } + saved
        automations.replaceAll(updated)
        _state.update { it.copy(automations = updated) }
        recordCloudSyncChanges()
        notify("Automation \"${name.take(80)}\" saved${if (watchRunning) " — the watch will apply it now." else "."}")
        return true
    }

    fun deleteAutomation(id: String) {
        if (rejectMutationWhileSyncing()) return
        val updated = _state.value.automations.filterNot { it.id == id }
        automations.replaceAll(updated)
        _state.update { it.copy(automations = updated) }
        recordCloudSyncChanges()
        notify("Automation removed.")
    }

    /**
     * A change made in the last few seconds may still be waiting on the backup debounce. Take one
     * snapshot before the view model goes away rather than losing it; the write happens on a
     * short-lived daemon thread, because private storage is not something to touch on the main
     * thread even while the app is closing.
     */
    override fun onCleared() {
        if (managedBackupJob?.isActive == true && localBackups.enabled) {
            val pinsNow = pins.all()
            val playlistsNow = playlists.all()
            val rulesNow = automations.all()
            Thread({
                runCatching { localBackups.write(pinsNow, playlistsNow, rulesNow) }
            }, "soundtrail-backup-flush").apply { isDaemon = true }.start()
        }
        super.onCleared()
    }

    private val watchRunning: Boolean get() = LocationWatchService.status.value.running

    // ----- Cloud sync: account auth plus client-side end-to-end encryption -----

    fun createCloudSyncAccount(server: String, email: String, password: String) {
        if (_state.value.syncBusy) return
        if (_state.value.backupBusy) {
            notify("Wait for the current backup operation to finish.")
            return
        }
        _state.update { it.copy(syncBusy = true) }
        viewModelScope.launch {
            try {
                val recoveryKey = cloudSync.createAccount(server, email, password)
                _state.update {
                    it.copy(
                        syncServer = cloudSync.serverUrl,
                        syncEffectiveServer = cloudSync.effectiveServerUrl,
                        syncUsingCustomServer = cloudSync.isUsingCustomServer,
                        syncEmail = cloudSync.accountEmail,
                        syncConnected = cloudSync.connected,
                        syncHasRecoveryKey = cloudSync.hasRecoveryKey,
                        syncLastSyncAt = cloudSync.lastSyncAt,
                        syncPendingChanges = cloudSync.pendingChangeCount(),
                        syncFailed = false,
                        syncError = null,
                        syncRecoveryKey = recoveryKey,
                        syncSessionId = cloudSync.sessionId,
                        syncSessionExpiresAt = cloudSync.sessionExpiresAt,
                        syncRollbackWarning = cloudSync.hasRollbackWarning
                    )
                }
                notify("Sync account created. Save the recovery key shown in Settings before leaving this device.")
            } catch (e: Exception) {
                notify(e.message ?: "Could not create the sync account.")
            } finally {
                _state.update { it.copy(syncBusy = false) }
            }
        }
    }

    fun signInCloudSync(server: String, email: String, password: String) {
        if (_state.value.syncBusy) return
        if (_state.value.backupBusy) {
            notify("Wait for the current backup operation to finish.")
            return
        }
        _state.update { it.copy(syncBusy = true) }
        viewModelScope.launch {
            try {
                cloudSync.signIn(server, email, password)
                _state.update {
                    it.copy(
                        syncServer = cloudSync.serverUrl,
                        syncEffectiveServer = cloudSync.effectiveServerUrl,
                        syncUsingCustomServer = cloudSync.isUsingCustomServer,
                        syncEmail = cloudSync.accountEmail,
                        syncConnected = cloudSync.connected,
                        syncHasRecoveryKey = cloudSync.hasRecoveryKey,
                        syncLastSyncAt = cloudSync.lastSyncAt,
                        syncPendingChanges = cloudSync.pendingChangeCount(),
                        syncFailed = false,
                        syncError = null,
                        syncRecoveryKey = null,
                        syncSessionId = cloudSync.sessionId,
                        syncSessionExpiresAt = cloudSync.sessionExpiresAt,
                        syncRollbackWarning = cloudSync.hasRollbackWarning
                    )
                }
                notify(if (cloudSync.hasRecoveryKey) "Sync account connected." else "Account connected. Enter your saved recovery key to sync this device.")
            } catch (e: Exception) {
                notify(e.message ?: "Could not sign in to the sync account.")
            } finally {
                _state.update { it.copy(syncBusy = false) }
            }
        }
    }

    fun unlockCloudSync(rawKey: String) {
        try {
            cloudSync.unlockRecoveryKey(rawKey)
            _state.update {
                it.copy(
                    syncHasRecoveryKey = cloudSync.hasRecoveryKey,
                    syncPendingChanges = cloudSync.pendingChangeCount(),
                    syncFailed = false,
                    syncError = null
                )
            }
            notify("Recovery key saved securely on this device. Tap Sync now to merge your library.")
        } catch (e: CloudSyncException) {
            notify(e.message ?: "That recovery key is not valid.")
        }
    }

    fun showCloudRecoveryKey() {
        val key = cloudSync.recoveryKeyForDisplay()
        if (key == null) notify("No recovery key is available on this device. Enter the key you saved when the account was created.")
        else _state.update { it.copy(syncRecoveryKey = key) }
    }

    fun forgetCloudRecoveryKey() {
        cloudSync.forgetRecoveryKey()
        _state.update { it.copy(syncHasRecoveryKey = false, syncRecoveryKey = null) }
        notify("This device's saved key was removed. Enter your recovery key again to sync.")
    }

    fun dismissCloudRecoveryKey() = _state.update { it.copy(syncRecoveryKey = null) }

    /**
     * Asks the server whether this device's session is still the one it issued, and renews it when
     * expiry is inside a week.
     *
     * Called on app start and before every sync. The throttle to once a day lives in
     * [CloudSyncService.refreshSession], because renewing invalidates the old token the moment the
     * server answers — doing it per request would be a self-inflicted sign-out.
     *
     * A network failure here is deliberately quiet: the check is an optimisation, and the sync that
     * follows reports its own failures. A *lost* session is not quiet, because every later request
     * would fail against a token the server has already revoked.
     */
    private suspend fun refreshSyncSession(force: Boolean = false) {
        if (!cloudSync.connected) return
        val outcome = try {
            withContext(Dispatchers.IO) { cloudSync.refreshSession(force) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        _state.update {
            it.copy(
                syncSessionId = cloudSync.sessionId,
                syncSessionExpiresAt = cloudSync.sessionExpiresAt
            )
        }
        if (outcome == SessionRenewal.Lost) {
            cloudSync.forgetSession()
            _state.update {
                it.copy(
                    syncConnected = false,
                    syncSessionId = null,
                    syncSessions = emptyList(),
                    syncError = "Your sync session ended. Sign in again to keep syncing.",
                    syncFailed = false
                )
            }
            notify("Your sync session ended on the server. Sign in again — your library on this device is untouched.")
        }
    }

    /** The account's signed-in devices, newest first. Ids and dates only; never a token. */
    fun loadSyncSessions() {
        if (_state.value.syncSessionsLoading || !cloudSync.connected) return
        _state.update { it.copy(syncSessionsLoading = true, syncSessionsError = null) }
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.IO) { cloudSync.sessions() }
                _state.update { it.copy(syncSessions = list.sessions) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(syncSessionsError = e.message ?: "Could not list the signed-in devices.")
                }
            } finally {
                _state.update { it.copy(syncSessionsLoading = false) }
            }
        }
    }

    /**
     * Signs one device out.
     *
     * If the id turns out to be this device's — which the server says with `signedOut` — this
     * handles it exactly like signing out here: the credentials go, the local library stays.
     */
    fun signOutSyncSession(sessionId: String) {
        if (_state.value.syncBusy) return
        _state.update { it.copy(syncBusy = true) }
        viewModelScope.launch {
            try {
                when (val outcome = withContext(Dispatchers.IO) { cloudSync.signOutSession(sessionId) }) {
                    SessionSignOut.RevokedOther -> {
                        notify("That device was signed out.")
                        val list = withContext(Dispatchers.IO) { cloudSync.sessions() }
                        _state.update { it.copy(syncSessions = list.sessions, syncSessionsError = null) }
                    }
                    SessionSignOut.SignedOutThisDevice -> {
                        _state.update {
                            it.copy(
                                syncConnected = false,
                                syncHasRecoveryKey = cloudSync.hasRecoveryKey,
                                syncSessions = emptyList(),
                                syncSessionId = null,
                                syncRecoveryKey = null
                            )
                        }
                        notify("That was this device's own session, so this device is signed out too. Your library here is untouched.")
                    }
                    is SessionSignOut.Refused -> notify(outcome.message)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notify(e.message ?: "Could not sign that device out.")
            } finally {
                _state.update { it.copy(syncBusy = false) }
            }
        }
    }

    /**
     * Changes the account password.
     *
     * The server signs every session out, this one included, and the token in its response is the
     * only one still working — [CloudSyncService.changePassword] stores that pair before it
     * returns, so the success message below is never claiming a state the app does not have.
     *
     * An unknown outcome claims neither success nor failure. The server may have changed the
     * password and revoked this device, or may never have seen the request, so the answer comes
     * from asking the server rather than from guessing.
     */
    fun changeSyncPassword(current: String, next: String, confirm: String) {
        if (_state.value.syncPasswordBusy) return
        if (next != confirm) {
            notify("The two new passwords do not match.")
            return
        }
        _state.update { it.copy(syncPasswordBusy = true) }
        viewModelScope.launch {
            try {
                when (val outcome = withContext(Dispatchers.IO) { cloudSync.changePassword(current, next) }) {
                    is PasswordChange.Changed -> {
                        // The new token and session id are already stored — changePassword writes
                        // them before it returns — so this state update is a report, not the thing
                        // that makes the sign-in real.
                        _state.update {
                            it.copy(
                                syncSessionId = cloudSync.sessionId,
                                syncSessionExpiresAt = cloudSync.sessionExpiresAt,
                                syncSessions = emptyList(),
                                syncPasswordDone = System.currentTimeMillis()
                            )
                        }
                        val revoked = if (outcome.revokedSessions > 0) {
                            " (${outcome.revokedSessions} ${if (outcome.revokedSessions == 1) "session" else "sessions"})"
                        } else ""
                        notify(
                            "Password changed. All other devices have been signed out$revoked. " +
                                "Your recovery key is unchanged — the password signs you in, it never decrypts anything."
                        )
                    }
                    PasswordChange.WrongCurrentPassword -> notify("That is not your current password.")
                    is PasswordChange.Refused -> notify(outcome.message)
                    PasswordChange.Unknown -> {
                        val check = withContext(Dispatchers.IO) {
                            runCatching { cloudSync.refreshSession(force = true) }.getOrNull()
                        }
                        if (check == SessionRenewal.Lost || !cloudSync.connected) {
                            cloudSync.forgetSession()
                            _state.update {
                                it.copy(syncConnected = false, syncSessions = emptyList(), syncSessionId = null)
                            }
                            notify(
                                "The password change did not come back, and this device is no longer signed in. " +
                                    "The server may have changed it and signed every device out. Sign in again to " +
                                    "find out which — your library on this device is untouched."
                            )
                        } else {
                            _state.update {
                                it.copy(
                                    syncSessionId = cloudSync.sessionId,
                                    syncSessionExpiresAt = cloudSync.sessionExpiresAt
                                )
                            }
                            notify(
                                "The server did not answer, so the password may or may not have changed. This " +
                                    "device is still signed in. If your other devices ask for a password, use the new one."
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notify(e.message ?: "Could not change the password.")
            } finally {
                _state.update { it.copy(syncPasswordBusy = false) }
            }
        }
    }

    /**
     * Puts the library back on a server whose history went backwards.
     *
     * Offered only when [CloudSyncService.sync] reported a rollback, and it is an offer rather than
     * something the app does on its own: a server restored from a backup is a legitimate thing for
     * the person who runs it to have done, and re-pushing writes to their server.
     */
    fun repushSyncJournal() {
        if (_state.value.syncRepushBusy) return
        _state.update { it.copy(syncRepushBusy = true) }
        viewModelScope.launch {
            try {
                val uploaded = withContext(Dispatchers.IO) { cloudSync.repushJournal() }
                _state.update {
                    it.copy(
                        syncRollbackWarning = cloudSync.hasRollbackWarning,
                        syncPendingChanges = cloudSync.pendingChangeCount()
                    )
                }
                notify(
                    if (uploaded == 0) "Nothing needed re-pushing — this device has no stored changes."
                    else "Re-pushed $uploaded encrypted ${if (uploaded == 1) "record" else "records"} to the server."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notify(e.message ?: "Could not re-push your library to the server.")
            } finally {
                _state.update { it.copy(syncRepushBusy = false) }
            }
        }
    }

    fun syncCloudData() = runCloudSync(showMessages = true)

    fun setCloudSyncAutoEnabled(enabled: Boolean) {
        cloudSync.setAutoSyncEnabled(enabled)
        _state.update { it.copy(syncAutoEnabled = enabled, syncError = null, syncFailed = false) }
        if (enabled && cloudSync.connected && cloudSync.hasRecoveryKey) runCloudSync(showMessages = false)
    }

    private fun runCloudSync(showMessages: Boolean) {
        if (_state.value.syncBusy) return
        if (_state.value.backupBusy || _state.value.offlineAudioBusy ||
            _state.value.jellyfinDownloads.isNotEmpty()
        ) {
            if (showMessages) notify("Wait for the current backup or audio download to finish before syncing.")
            return
        }
        if (!cloudSync.connected) {
            if (showMessages) notify("Sign in to your sync account first.")
            return
        }
        if (!cloudSync.hasRecoveryKey) {
            if (showMessages) notify("Enter the recovery key you saved when you created the account.")
            return
        }
        _state.update { it.copy(syncBusy = true, syncError = null, syncFailed = false) }
        viewModelScope.launch {
            try {
                // Renew before pushing rather than after a 401 has already cost the listener a
                // sync: the old token is dead the moment the server answers a renewal.
                refreshSyncSession()
                if (!cloudSync.connected) return@launch
                val result = withContext(Dispatchers.IO) { cloudSync.sync() }
                _state.update {
                    it.copy(
                        pins = pins.all(), playlists = playlists.all(), automations = automations.all(),
                        syncConnected = cloudSync.connected,
                        syncHasRecoveryKey = cloudSync.hasRecoveryKey,
                        syncEffectiveServer = cloudSync.effectiveServerUrl,
                        syncUsingCustomServer = cloudSync.isUsingCustomServer,
                        syncLastSyncAt = cloudSync.lastSyncAt,
                        syncPendingChanges = cloudSync.pendingChangeCount(),
                        syncFailed = false,
                        syncError = result.compactionWarning ?: result.rollbackWarning,
                        syncRollbackWarning = cloudSync.hasRollbackWarning
                    )
                }
                refreshOfflineAudioState()
                appAnalytics.recordIfEnabled(
                    AppMetricKey.SYNC_RUNS,
                    enabled = appSettings.shareAnonymousAnalytics
                )
                maybeFlushAnonymousAnalytics(force = true)
                if (showMessages) {
                    val warning = result.compactionWarning?.let { " History checkpoint warning: $it" }.orEmpty()
                    // A server whose history went backwards is a warning, not a failure: the sync
                    // completed, the library here is intact, and restoring a server is a legitimate
                    // thing for its owner to have done.
                    val rollback = result.rollbackWarning?.let { " $it" }.orEmpty()
                    notify(
                        "Synced ${counted(result.pins, "pin")}, ${counted(result.playlists, "playlist")}, " +
                            "${counted(result.automations, "automation")}. " +
                            "${result.uploaded} changes sent, ${result.downloaded} received.$warning$rollback"
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val message = e.message ?: "Cloud sync failed. Your local data is unchanged."
                _state.update {
                    it.copy(
                        syncError = message,
                        syncFailed = true,
                        syncPendingChanges = cloudSync.pendingChangeCount()
                    )
                }
                if (showMessages) notify(message)
            } finally {
                _state.update {
                    it.copy(syncBusy = false, syncPendingChanges = cloudSync.pendingChangeCount())
                }
            }
        }
    }

    fun disconnectCloudSync() {
        if (_state.value.syncBusy) return
        _state.update { it.copy(syncBusy = true) }
        viewModelScope.launch {
            try {
                cloudSync.disconnect()
                _state.update {
                    it.copy(
                        syncConnected = false, syncHasRecoveryKey = false,
                        syncEffectiveServer = cloudSync.effectiveServerUrl,
                        syncUsingCustomServer = cloudSync.isUsingCustomServer,
                        syncRecoveryKey = null, syncLastSyncAt = cloudSync.lastSyncAt,
                        syncSessions = emptyList(), syncSessionId = null, syncSessionExpiresAt = 0L,
                        syncRollbackWarning = false
                    )
                }
                notify("Signed out of cloud sync on this device. Local pins and playlists are untouched.")
            } finally {
                _state.update { it.copy(syncBusy = false) }
            }
        }
    }

    fun deleteCloudSyncAccount() {
        if (_state.value.syncBusy) return
        _state.update { it.copy(syncBusy = true) }
        viewModelScope.launch {
            try {
                cloudSync.deleteAccount()
                _state.update {
                    it.copy(
                        syncConnected = false, syncHasRecoveryKey = false, syncEmail = "",
                        syncEffectiveServer = cloudSync.effectiveServerUrl,
                        syncUsingCustomServer = cloudSync.isUsingCustomServer,
                        syncRecoveryKey = null, syncLastSyncAt = 0L, syncPendingChanges = 0,
                        syncFailed = false, syncError = null,
                        syncSessions = emptyList(), syncSessionId = null, syncSessionExpiresAt = 0L,
                        syncRollbackWarning = false
                    )
                }
                notify("Sync account and remote encrypted history deleted. This device's library is untouched.")
            } catch (e: Exception) {
                notify(e.message ?: "Could not delete the sync account.")
            } finally {
                _state.update { it.copy(syncBusy = false) }
            }
        }
    }

    private fun buildOfflineAudioItems(
        playlistSnapshot: List<Playlist>,
        storedFiles: List<StoredAudioFile> = files.listStoredAudio()
    ): List<OfflineAudioItem> {
        val linked = mutableMapOf<String, Pair<PlaylistItem, String>>()
        playlistSnapshot.forEach { playlist ->
            playlist.items.forEach { item ->
                item.localFile?.let { name ->
                    if (name !in linked) linked[name] = item to playlist.name
                }
            }
        }
        return storedFiles.map { stored ->
            val reference = linked[stored.name]
            val item = reference?.first
            val playlistName = reference?.second
            OfflineAudioItem(
                fileName = stored.name,
                title = item?.title ?: "Unlinked audio file",
                detail = if (item == null) "Not attached to a playlist song" else
                    listOf(item.artist.ifBlank { "Unknown artist" }, playlistName.orEmpty())
                        .filter(String::isNotBlank).joinToString(" · "),
                sizeBytes = stored.sizeBytes
            )
        }
    }

    private fun refreshOfflineAudioState() {
        // A car that is open on a list should see the change without being reopened.
        hub.notifyLibraryChanged()
        val currentPlaylists = playlists.all()
        val storedFiles = files.listStoredAudio()
        _state.update {
            it.copy(
                playlists = currentPlaylists,
                offlineAudioFiles = buildOfflineAudioItems(currentPlaylists, storedFiles),
                audioStorageBytes = storedFiles.sumOf { file -> file.sizeBytes }
            )
        }
    }

    private fun recordCloudSyncChanges() {
        // Cloud sync is opt-in. Before sign-in (or while signed out), keep no duplicate journal;
        // the first sync seeds local data and later syncs diff against the last applied snapshot.
        if (!cloudSync.connected) return
        hub.notifyLibraryChanged()
        runCatching { cloudSync.observeLocalChanges() }
        _state.update { it.copy(syncPendingChanges = cloudSync.pendingChangeCount()) }
    }

    // ----- Managed backups: rolling snapshots the app keeps for itself -----

    /**
     * Writes a snapshot immediately, even when automatic snapshots are switched off — pressing
     * the button is itself a request to keep this state.
     */
    fun backupLocalNow() {
        if (_state.value.managedBackups.busy) return
        managedBackupJob?.cancel()
        _state.update { it.copy(managedBackups = it.managedBackups.copy(busy = true)) }
        viewModelScope.launch {
            val written = writeManagedBackup(evenWhenDisabled = true)
            notify(
                if (written == null) {
                    "Couldn't write an on-device backup. Check that this device has free storage."
                } else {
                    "On-device backup saved — ${counted(written.pins, "pin")}, " +
                        "${counted(written.playlists, "playlist")}, " +
                        "${counted(written.automations, "automation")}."
                }
            )
        }
    }

    /**
     * Debounced after any store write. The existing job is cancelled, so a long series of edits
     * ends with one snapshot a few seconds after the last one rather than a file per keystroke.
     */
    private fun scheduleManagedBackup() {
        if (!localBackups.enabled) return
        managedBackupJob?.cancel()
        managedBackupJob = viewModelScope.launch {
            delay(MANAGED_BACKUP_DEBOUNCE_MS)
            writeManagedBackup()
        }
    }

    private suspend fun writeManagedBackup(evenWhenDisabled: Boolean = false): ManagedBackup? {
        var written: ManagedBackup? = null
        val kept = withContext(Dispatchers.IO) {
            runCatching {
                written = localBackups.write(
                    pins.all(), playlists.all(), automations.all(),
                    evenWhenDisabled = evenWhenDisabled
                )
            }
            // A listing that fails says nothing about what is on disk, so the screen keeps the
            // list it already had rather than claiming every snapshot disappeared.
            runCatching { localBackups.list() }.getOrNull()
        }
        _state.update {
            it.copy(
                managedBackups = it.managedBackups.copy(
                    backups = kept ?: it.managedBackups.backups,
                    busy = false
                )
            )
        }
        return written
    }

    /** Turns the automatic snapshots on or off; existing files are left alone. */
    fun setManagedBackupsEnabled(enabled: Boolean) {
        localBackups.enabled = enabled
        _state.update { it.copy(managedBackups = it.managedBackups.copy(enabled = enabled)) }
        if (enabled) {
            scheduleManagedBackup()
            notify("Automatic on-device backups on. The newest ${ManagedBackupStore.MAX_KEPT} snapshots are kept.")
        } else {
            managedBackupJob?.cancel()
            notify("Automatic on-device backups off. Snapshots already here are kept.")
        }
    }

    /**
     * Restores one snapshot through the same additive merge as an imported file: anything
     * missing comes back, and anything edited since is kept as it is.
     */
    fun restoreManagedBackup(fileName: String) {
        if (_state.value.managedBackups.busy) return
        _state.update { it.copy(managedBackups = it.managedBackups.copy(busy = true)) }
        viewModelScope.launch {
            try {
                val brought = withContext(Dispatchers.IO) { localBackups.read(fileName) }
                val result = mergeBackupContents(brought)
                notify(
                    if (result.total == 0) {
                        "That snapshot had nothing new — everything in it is already on this device."
                    } else {
                        "Restored ${counted(result.pins, "pin")}, " +
                            "${counted(result.playlists, "playlist")}, " +
                            "${counted(result.songs, "song")}, and " +
                            "${counted(result.automations, "automation")} from the on-device " +
                            "backup. Items already here were kept."
                    }
                )
            } catch (e: BackupException) {
                notify(e.message ?: "Couldn't restore that on-device backup.")
            } catch (e: Exception) {
                notify("Couldn't restore that on-device backup.")
            } finally {
                _state.update {
                    it.copy(managedBackups = it.managedBackups.copy(busy = false))
                }
            }
        }
    }

    fun deleteManagedBackups() {
        if (_state.value.managedBackups.busy) return
        _state.update { it.copy(managedBackups = it.managedBackups.copy(busy = true)) }
        viewModelScope.launch {
            val (removed, left) = withContext(Dispatchers.IO) {
                val gone = runCatching { localBackups.clear() }.getOrDefault(0)
                gone to runCatching { localBackups.list() }.getOrDefault(emptyList())
            }
            _state.update {
                it.copy(managedBackups = it.managedBackups.copy(backups = left, busy = false))
            }
            notify("Removed ${counted(removed, "on-device backup")}.")
        }
    }

    private data class BackupMergeResult(
        val pins: Int,
        val playlists: Int,
        val songs: Int,
        val automations: Int
    ) {
        val total: Int get() = pins + playlists + songs + automations
    }

    /** The one merge path shared by the document picker and the managed snapshots. */
    private fun mergeBackupContents(brought: BackupContents): BackupMergeResult {
        val restored = brought.copy(
            playlists = brought.playlists.map { playlist ->
                playlist.copy(items = playlist.items.map { item ->
                    item.copy(localFile = item.localFile?.takeIf(files::exists))
                })
            }
        )
        val addedPins = pins.merge(restored.pins)
        val (addedPlaylists, addedSongs) = playlists.merge(restored.playlists)
        val addedRules = automations.merge(restored.automations)
        _state.update {
            it.copy(
                pins = pins.all(),
                playlists = playlists.all(),
                automations = automations.all()
            )
        }
        refreshOfflineAudioState()
        recordCloudSyncChanges()
        return BackupMergeResult(addedPins, addedPlaylists, addedSongs, addedRules)
    }

    // ----- Backup: export and import of everything local -----

    /**
     * Writes every pin, playlist, and automation to the file the user just picked.
     * The file goes wherever the system file picker sends it; nothing is uploaded.
     */
    fun exportBackup(uri: Uri) {
        if (_state.value.syncBusy || _state.value.backupBusy || _state.value.offlineAudioBusy ||
            _state.value.jellyfinDownloads.isNotEmpty()
        ) {
            notify("Wait for the current sync, backup, or audio operation to finish.")
            return
        }
        _state.update { it.copy(backupBusy = true) }
        viewModelScope.launch {
            try {
                val currentPins = pins.all()
                val currentPlaylists = playlists.all()
                val currentRules = automations.all()
                val text = withContext(Dispatchers.IO) {
                    BackupFormat.export(currentPins, currentPlaylists, currentRules)
                }
                val written = withContext(Dispatchers.IO) { writeText(uri, text) }
                if (written) {
                    recordAppMetric(AppMetricKey.BACKUPS_CREATED)
                    notify(
                        "Backup saved — ${counted(currentPins.size, "pin")}, " +
                            "${counted(currentPlaylists.size, "playlist")}, " +
                            "${counted(currentRules.size, "automation")}."
                    )
                } else {
                    notify("Couldn't write that file. Try a different location.")
                }
            } catch (e: Exception) {
                notify(e.message ?: "Couldn't export a backup.")
            } finally {
                _state.update { it.copy(backupBusy = false) }
            }
        }
    }

    /**
     * Reads a backup and merges it into what is already here. Ids that exist are kept
     * locally, so importing twice (or importing an older file) never loses an edit.
     * Audio files are not carried by backups; a reference to a file this device does not
     * have is dropped rather than imported broken.
     */
    fun importBackup(uri: Uri) {
        if (rejectMutationWhileSyncing() || _state.value.backupBusy ||
            _state.value.jellyfinDownloads.isNotEmpty()
        ) return
        _state.update { it.copy(backupBusy = true) }
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) { readText(uri) }
                    ?: throw BackupException("Couldn't read that file.")
                if (ShareCardFormat.isShareDocument(text)) {
                    val pkg = withContext(Dispatchers.IO) { ShareCardFormat.parse(text) }
                    mergeSharePackage(pkg)
                    return@launch
                }
                val brought = withContext(Dispatchers.IO) { BackupFormat.parse(text) }
                val result = mergeBackupContents(brought)
                if (result.total == 0) {
                    notify("Nothing new in that backup — everything it holds is already on this device.")
                } else {
                    notify(
                        "Imported ${counted(result.pins, "new pin")}, " +
                            "${counted(result.playlists, "playlist")}, " +
                            "${counted(result.songs, "song")}, and " +
                            "${counted(result.automations, "automation")}. " +
                            "Items already on this device were kept."
                    )
                }
            } catch (e: BackupException) {
                notify(e.message ?: "That file is not a Soundtrail backup.")
            } catch (e: Exception) {
                notify("Couldn't import that backup.")
            } finally {
                _state.update { it.copy(backupBusy = false) }
            }
        }
    }

    private fun counted(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

    fun importShareText(rawText: String): Boolean {
        if (PassportFormat.looksLikePassport(rawText)) {
            return importPassportText(rawText)
        }
        if (!ShareCardFormat.isShareDocument(rawText)) return false
        if (rejectMutationWhileSyncing()) return true
        return runCatching {
            val pkg = ShareCardFormat.parse(rawText)
            mergeSharePackage(pkg)
            true
        }.getOrElse { err ->
            notify(err.message ?: "Couldn't import that Soundtrail share card.")
            true
        }
    }

    /**
     * Imports a SoundTrail Passport from a `soundtrail://passport/...` link, `STPASS1:...` code,
     * or JSON text. Strictly additive and idempotent: never overwrites existing pins or trails.
     */
    fun importPassportText(rawText: String): Boolean {
        if (rejectMutationWhileSyncing()) return true
        val passport = PassportFormat.parse(rawText)
        if (passport == null) {
            notify("That doesn't look like a valid Soundtrail Passport.")
            return false
        }
        if (passport.isEmpty) {
            notify("That Soundtrail Passport has no pins or trails to import.")
            return true
        }
        val addedPins = pins.merge(passport.pins)
        val (addedPlaylists, _) = playlists.merge(passport.playlists)
        val addedTrails = trailStore.merge(passport.trails)
        val firstTrailId = passport.trails.firstOrNull()?.id
        _state.update {
            it.copy(
                pins = pins.all(),
                playlists = playlists.all(),
                trails = trailStore.all(),
                activeTrailId = firstTrailId ?: it.activeTrailId
            )
        }
        hub.notifyLibraryChanged()
        recordCloudSyncChanges()
        if (addedPins == 0 && addedTrails == 0 && addedPlaylists == 0) {
            notify("Everything in that Passport is already saved on this device.")
        } else {
            val parts = buildList {
                if (addedPins > 0) add(counted(addedPins, "pin"))
                if (addedTrails > 0) add(counted(addedTrails, "trail"))
                if (addedPlaylists > 0) add(counted(addedPlaylists, "playlist"))
            }.joinToString(", ")
            notify("Imported $parts from Passport.")
        }
        return true
    }

    /** Imports a SoundTrail Passport `.json` file selected through the system document picker. */
    fun importPassportFile(uri: Uri) {
        if (rejectMutationWhileSyncing()) return
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) { runCatching { readText(uri) }.getOrNull() }
            if (text.isNullOrBlank()) {
                notify("Couldn't read that Passport file.")
            } else {
                importPassportText(text)
            }
        }
    }

    private fun mergeSharePackage(pkg: mob5824.soundtrail.app.data.SharePackage) {
        val addedPins = pins.merge(pkg.pins)
        val addedTrails = trailStore.merge(pkg.trails)
        val newTrailId = pkg.trails.firstOrNull()?.id
        _state.update {
            it.copy(
                pins = pins.all(),
                trails = trailStore.all(),
                activeTrailId = newTrailId ?: it.activeTrailId
            )
        }
        hub.notifyLibraryChanged()
        recordCloudSyncChanges()
        if (addedPins == 0 && addedTrails == 0) {
            notify("Everything in that share card is already saved on this device.")
        } else {
            val parts = buildList {
                if (addedPins > 0) add(counted(addedPins, "soundspot"))
                if (addedTrails > 0) add(counted(addedTrails, "Sound Trail"))
            }.joinToString(" and ")
            notify("Imported $parts.")
        }
    }

    private fun writeText(uri: Uri, text: String): Boolean {
        val resolver = getApplication<Application>().contentResolver
        return runCatching {
            // "wt" truncates a pre-existing file; not every provider accepts a mode, so fall back.
            val stream = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
                ?: resolver.openOutputStream(uri)
                ?: error("No writable stream for that file.")
            stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        }.isSuccess
    }

    private fun readText(uri: Uri): String? {
        val resolver = getApplication<Application>().contentResolver
        val bytes = runCatching {
            resolver.openInputStream(uri)?.use { stream -> stream.readBytes() }
        }.getOrNull() ?: return null
        if (bytes.size > BackupFormat.MAX_CHARS * 4) {
            throw BackupException("That file is too large to be a Soundtrail backup.")
        }
        return bytes.toString(Charsets.UTF_8)
    }

    fun addPin(input: PinInput): Boolean {
        if (rejectMutationWhileSyncing()) return false
        val effectiveUrl = input.url.trim().ifBlank {
            input.collectionTracks.firstOrNull { it.url.isNotBlank() }?.url.orEmpty()
        }
        val effectiveTitle = input.title.trim().ifBlank {
            input.collectionName?.trim().orEmpty()
        }
        val link = MusicLinkParser.fromText(effectiveUrl)
        val point = input.point
        when {
            link == null -> {
                notify("Search YouTube Music and pick a song, album, or playlist, or paste a Jellyfin link.")
                return false
            }
            effectiveTitle.isBlank() -> { notify("Add a title first."); return false }
            point == null || !point.isValid() -> {
                notify("Search an address, find your location, or enter valid coordinates."); return false
            }
        }
        val currentPins = _state.value.pins
        val existing = input.editPinId?.let { editId ->
            currentPins.firstOrNull { it.id == editId }
        }
        val pin = MusicPin(
            id = existing?.id ?: UUID.randomUUID().toString(),
            title = effectiveTitle.take(120),
            artist = input.artist.trim().take(120),
            place = input.place.trim().ifBlank { "Somewhere special" }.take(100),
            note = input.note.trim().take(280),
            url = link.url,
            provider = link.provider,
            point = point,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            autoPlayOnArrival = input.autoPlayOnArrival,
            icon = input.icon
        )
        return try {
            val updated = (currentPins.filterNot { it.id == pin.id } + pin)
                .sortedByDescending { it.createdAt }
            pins.replaceAll(updated)
            if (existing == null &&
                _state.value.location?.let { it.distanceTo(point) <= PinArrivalPolicy.EXIT_RADIUS_METERS } == true
            ) {
                arrivalState.markPresent(pin.id)
            }
            _state.update { it.copy(pins = updated) }
            val attachedTracks = input.collectionTracks
            val attachedName = input.collectionName?.trim().orEmpty()
            var attachedSavedCount = 0
            if (attachedTracks.isNotEmpty() && attachedName.isNotEmpty()) {
                val sources = attachedTracks.map { t ->
                    ImportTrack(
                        title = t.title,
                        artist = t.artist,
                        link = t.url,
                        durationMs = t.durationMs
                    )
                }
                val currentLists = _state.value.playlists
                val existingList = currentLists.firstOrNull {
                    it.name.equals(attachedName, ignoreCase = true)
                }
                val resolvedName = existingList?.name ?: PlaylistImporter.importedName(
                    attachedName, MusicProvider.YOUTUBE_MUSIC, currentLists
                )
                val targetList = existingList ?: Playlist(
                    id = UUID.randomUUID().toString(),
                    name = resolvedName,
                    items = emptyList(),
                    createdAt = System.currentTimeMillis(),
                    place = pin.place
                )
                val merged = PlaylistImporter.rows(sources, existing = targetList.items)
                val filled = targetList.copy(
                    items = targetList.items + merged.items,
                    place = pin.place
                )
                if (filled.items.isNotEmpty()) {
                    val updatedLists = if (existingList == null) currentLists + filled
                    else currentLists.map { if (it.id == filled.id) filled else it }
                    playlists.replaceAll(updatedLists)
                    _state.update { it.copy(playlists = updatedLists) }
                    attachedSavedCount = filled.items.size
                }
            }
            hub.notifyLibraryChanged()
            recordCloudSyncChanges()
            recordAppMetric(if (existing != null) AppMetricKey.PINS_EDITED else AppMetricKey.PINS_CREATED)
            if (existing != null) {
                notify("Updated ${pin.title} at ${pin.place}.")
            } else {
                val suffix = buildString {
                    if (attachedSavedCount > 0) {
                        append(" ($attachedSavedCount songs)")
                    }
                    if (pin.autoPlayOnArrival) {
                        append(" (pre-approved to always play on arrival)")
                    }
                }
                notify("Pinned ${pin.title} to ${pin.place}$suffix.")
            }
            true
        } catch (_: Exception) {
            notify("Couldn't save this pin. Please try again.")
            false
        }
    }

    fun togglePinAutoPlay(id: String) {
        if (rejectMutationWhileSyncing()) return
        val currentPins = _state.value.pins
        val target = currentPins.firstOrNull { it.id == id } ?: return
        val nextApproved = !target.autoPlayOnArrival
        try {
            val updated = currentPins.map { pin ->
                if (pin.id == id) pin.copy(autoPlayOnArrival = nextApproved) else pin
            }
            pins.replaceAll(updated)
            _state.update { it.copy(pins = updated) }
            recordCloudSyncChanges()
            val label = if (PinArrivalPolicy.isGenericPlace(target.place)) target.title else target.place
            if (nextApproved) {
                val watchHint = if (watchRunning) "" else " Turn on Arrival watch to trigger automatically in the background."
                notify("Pre-approved $label to always play on arrival.$watchHint")
            } else {
                notify("Soundtrail will ask before playing when you arrive at $label.")
            }
        } catch (_: Exception) {
            notify("Couldn't update that pin.")
        }
    }

    fun setPinArrivalAlerts(enabled: Boolean) {
        appSettings.pinArrivalAlerts = enabled
        _state.update {
            it.copy(
                pinArrivalAlerts = enabled,
                arrivalPrompt = if (enabled) it.arrivalPrompt else null
            )
        }
        notify(
            if (enabled) "Pin arrival notifications enabled."
            else "Pin arrival notifications turned off."
        )
    }

    fun saveHomePlace(point: GeoPoint, label: String, radiusMeters: Double): Boolean {
        if (!point.isValid()) {
            notify("Pick an address, find your location, or enter valid Home coordinates.")
            return false
        }
        if (!radiusMeters.isFinite() ||
            radiusMeters !in HomePlace.MIN_RADIUS_METERS..HomePlace.MAX_RADIUS_METERS
        ) {
            notify("Home radius must be 20–2000 meters.")
            return false
        }
        val cleanLabel = label.trim().ifBlank { HomePlace.DEFAULT_LABEL }.take(80)
        val wasUnset = _state.value.homePlace == null
        val home = HomePlace(point = point, label = cleanLabel, radiusMeters = radiusMeters)
        appSettings.homePlace = home
        val nextTimeOnly = if (wasUnset) {
            appSettings.timeRulesOnlyAtHome = true
            true
        } else {
            appSettings.timeRulesOnlyAtHome
        }
        _state.update {
            it.copy(
                homePlace = home,
                timeRulesOnlyAtHome = nextTimeOnly
            )
        }
        val note = if (nextTimeOnly) " Time-based triggers will fire only there." else ""
        notify("Home set to ${home.label} (${home.radiusMeters.toInt()} m).$note")
        return true
    }

    fun clearHomePlace() {
        appSettings.homePlace = null
        appSettings.timeRulesOnlyAtHome = false
        _state.update { it.copy(homePlace = null, timeRulesOnlyAtHome = false) }
        notify("Home location cleared. Time-based triggers are no longer restricted to Home.")
    }

    fun setTimeRulesOnlyAtHome(enabled: Boolean) {
        val home = _state.value.homePlace
        if (enabled && home == null) {
            notify("Set your Home location first so Soundtrail knows where Home is.")
            return
        }
        appSettings.timeRulesOnlyAtHome = enabled
        _state.update { it.copy(timeRulesOnlyAtHome = enabled) }
        val homeLabel = home?.label ?: HomePlace.DEFAULT_LABEL
        notify(
            if (enabled) "Time-based triggers will now go off only at $homeLabel."
            else "Time-based triggers can now go off anywhere."
        )
    }

    fun openArrivalPromptForPin(pinId: String) {
        val current = _state.value
        val allPins = current.pins.ifEmpty { pins.all() }
        val target = allPins.firstOrNull { it.id == pinId } ?: return
        val decision = PinArrivalPolicy.resolveForPin(
            pin = target,
            pins = allPins,
            playlists = current.playlists,
            automations = current.automations,
            trails = current.trails,
            autoPlayOverride = false
        ) ?: return
        _state.update { it.copy(arrivalPrompt = decision) }
    }

    fun answerArrivalPrompt(play: Boolean, alwaysApprove: Boolean = false) {
        val prompt = _state.value.arrivalPrompt ?: return
        _state.update { it.copy(arrivalPrompt = null) }
        LocationWatchService.cancelArrivalNotification(getApplication(), prompt.pin.id)
        if (alwaysApprove && !rejectMutationWhileSyncing()) {
            val clusterSet = prompt.clusterPinIds.toSet()
            val updated = _state.value.pins.map { pin ->
                if (pin.id in clusterSet) pin.copy(autoPlayOnArrival = true) else pin
            }
            runCatching {
                pins.replaceAll(updated)
                _state.update { it.copy(pins = updated) }
                recordCloudSyncChanges()
            }
        }
        if (play || alwaysApprove) {
            hub.play(prompt.entries, 0)
            notify(
                if (alwaysApprove) {
                    "Playing ${prompt.playlistLabel} — pre-approved to always play on arrival."
                } else {
                    "Playing ${prompt.playlistLabel}."
                }
            )
        }
    }

    private fun checkForegroundPinArrival(point: GeoPoint) {
        val current = _state.value
        val now = System.currentTimeMillis()
        val nowPlaying = player.state.value
        val activeIds = if (nowPlaying != null && (nowPlaying.playing || nowPlaying.buffering)) {
            hub.queueState.value.entries.mapTo(HashSet()) { it.mediaId }
        } else {
            emptySet()
        }
        val outcome = PinArrivalPolicy.evaluate(
            location = point,
            pins = current.pins,
            playlists = current.playlists,
            automations = current.automations,
            trails = current.trails,
            previousInsidePinIds = arrivalState.insidePinIds(),
            nowMs = now,
            lastFiredAt = arrivalState::lastFiredAt,
            activePlayingMediaIds = activeIds
        )
        arrivalState.saveInsidePinIds(outcome.insidePinIds)
        val decision = outcome.decision ?: return
        arrivalState.markFired(decision.clusterPinIds, now)
        LocationWatchService.postArrivalNotification(getApplication(), decision)
        if (decision.autoPlay) {
            hub.play(decision.entries, 0)
            notify(decision.notificationBody)
        } else {
            _state.update { it.copy(arrivalPrompt = decision) }
        }
    }

    fun deletePin(id: String) {
        if (rejectMutationWhileSyncing()) return
        try {
            val updated = _state.value.pins.filterNot { it.id == id }
            pins.replaceAll(updated)
            _state.update { it.copy(pins = updated) }
            recordCloudSyncChanges()
            notify("Pin removed.")
        } catch (_: Exception) {
            notify("Couldn't remove that pin.")
        }
    }

    // ----- ListenBrainz scrobbling -----

    fun refreshListenBrainzState() {
        val s = scrobbles.settings()
        _state.update {
            it.copy(
                listenBrainzEnabled = s.enabled,
                listenBrainzNowPlaying = s.announceNowPlaying,
                listenBrainzTokenMasked = s.maskedToken(),
                listenBrainzUser = s.userName,
                listenBrainzConfigured = s.isConfigured(),
                listenBrainzPending = scrobbles.pendingCount(),
                listenBrainzError = scrobbles.lastError.ifBlank { scrobbles.nowPlayingError },
                listenBrainzStatus = scrobbles.currentTrackStatusMessage()
            )
        }
    }

    fun setListenBrainzEnabled(enabled: Boolean) {
        scrobbles.settings().enabled = enabled
        if (enabled) scrobbles.flush()
        refreshListenBrainzState()
    }

    fun setListenBrainzNowPlaying(enabled: Boolean) {
        scrobbles.settings().announceNowPlaying = enabled
        refreshListenBrainzState()
    }

    fun clearListenBrainzPending() {
        scrobbles.clearPending()
        refreshListenBrainzState()
        notify("Cleared queued ListenBrainz listens.")
    }

    fun saveListenBrainzToken(rawToken: String) {
        val token = rawToken.trim()
        if (token.isEmpty()) {
            notify("Enter a ListenBrainz user token.")
            return
        }
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    mob5824.soundtrail.app.scrobble.ListenBrainzApi(getApplication()).validateToken(token)
                }
                if (!result.valid) {
                    notify(result.message.ifBlank { "ListenBrainz rejected that token." })
                    return@launch
                }
                val s = scrobbles.settings()
                s.token = token
                s.userName = result.userName
                s.enabled = true
                scrobbles.flush()
                refreshListenBrainzState()
                notify(
                    if (result.userName.isNotBlank()) "Connected to ListenBrainz as ${result.userName}."
                    else "ListenBrainz token saved."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notify(e.message ?: "Couldn't validate that ListenBrainz token.")
            }
        }
    }

    fun disconnectListenBrainz() {
        val s = scrobbles.settings()
        s.enabled = false
        s.token = ""
        s.userName = ""
        refreshListenBrainzState()
        notify("ListenBrainz disconnected on this device.")
    }

    // ----- Display & playback settings -----

    fun setShowAlbumCovers(enabled: Boolean) {
        coverArt.setEnabled(enabled)
        _state.update { it.copy(showAlbumCovers = enabled) }
        hub.refresh()
    }

    fun setYouTubePreferredClient(clientKey: String) {
        val normalized = AppSettingsPolicy.normalizeYouTubeClient(clientKey)
        youTubeMusic.setPreferredClient(normalized)
        _state.update { it.copy(youTubePreferredClient = normalized) }
    }

    // ----- Self-update & Play-Store-style cryptographic APK verification -----

    fun canInstallAppUpdates(): Boolean = appUpdater.canInstallPackages()

    fun unknownSourcesSettingsIntent() = appUpdater.unknownSourcesSettingsIntent()

    fun setAutoCheckUpdates(enabled: Boolean) {
        val identity = appUpdater.readInstalledIdentity()
        if (enabled && identity.storeLabel != null) {
            notify("Installed via ${identity.storeLabel} — let ${identity.storeLabel} manage automatic updates.")
            return
        }
        appSettings.autoCheckUpdates = enabled
        val nextAutoDownload = if (enabled) _state.value.appUpdate.autoDownloadEnabled else false
        if (!enabled) appSettings.autoDownloadUpdates = false
        _state.update {
            it.copy(
                appUpdate = it.appUpdate.copy(
                    autoCheckEnabled = enabled,
                    autoDownloadEnabled = nextAutoDownload
                )
            )
        }
        if (enabled) {
            checkForAppUpdate(manual = false)
        }
    }

    fun setAutoDownloadUpdates(enabled: Boolean) {
        val identity = appUpdater.readInstalledIdentity()
        if (enabled && identity.storeLabel != null) {
            notify("Installed via ${identity.storeLabel} — let ${identity.storeLabel} manage automatic updates.")
            return
        }
        if (enabled && !appSettings.autoCheckUpdates) {
            appSettings.autoCheckUpdates = true
        }
        appSettings.autoDownloadUpdates = enabled
        _state.update {
            it.copy(
                appUpdate = it.appUpdate.copy(
                    autoCheckEnabled = if (enabled) true else it.appUpdate.autoCheckEnabled,
                    autoDownloadEnabled = enabled
                )
            )
        }
        if (enabled && _state.value.appUpdate.available != null &&
            _state.value.appUpdate.phase == AppUpdatePhase.UPDATE_AVAILABLE
        ) {
            downloadAndVerifyAppUpdate()
        }
    }

    private fun maybeAutoCheckForUpdates() {
        val update = _state.value.appUpdate
        if (!update.autoCheckEnabled || update.storeInstallerLabel != null) return
        if (update.phase == AppUpdatePhase.CHECKING ||
            update.phase == AppUpdatePhase.DOWNLOADING ||
            update.phase == AppUpdatePhase.VERIFYING ||
            update.phase == AppUpdatePhase.VERIFIED_READY ||
            update.phase == AppUpdatePhase.INSTALLING
        ) {
            return
        }
        val elapsed = System.currentTimeMillis() - appSettings.lastUpdateCheckAtMs
        if (elapsed >= AppUpdatePolicy.AUTO_CHECK_INTERVAL_MS) {
            checkForAppUpdate(manual = false)
        }
    }

    fun checkForAppUpdate(manual: Boolean = true) {
        val currentPhase = _state.value.appUpdate.phase
        if (currentPhase == AppUpdatePhase.CHECKING ||
            currentPhase == AppUpdatePhase.DOWNLOADING ||
            currentPhase == AppUpdatePhase.VERIFYING
        ) {
            return
        }
        val identity = appUpdater.readInstalledIdentity()
        _state.update {
            it.copy(
                appUpdate = it.appUpdate.copy(
                    phase = AppUpdatePhase.CHECKING,
                    installedVersionName = identity.versionName,
                    installedVersionCode = identity.versionCode,
                    installedSignerSha256 = identity.primarySignerSha256,
                    installedSignerKind = identity.signerKind,
                    storeInstallerLabel = identity.storeLabel,
                    statusMessage = "Checking GitHub Releases…",
                    error = null
                )
            )
        }
        viewModelScope.launch {
            try {
                val candidate = appUpdater.fetchLatestCandidate()
                appSettings.lastUpdateCheckAtMs = System.currentTimeMillis()
                if (candidate == null ||
                    !AppUpdatePolicy.isNewerRelease(
                        installedVersionCode = identity.versionCode,
                        installedVersionName = identity.versionName,
                        candidate = candidate
                    )
                ) {
                    _state.update {
                        it.copy(
                            appUpdate = it.appUpdate.copy(
                                phase = AppUpdatePhase.UP_TO_DATE,
                                available = null,
                                statusMessage = "Soundtrail ${identity.versionName} is up to date.",
                                error = null
                            )
                        )
                    }
                    if (manual) notify("Soundtrail ${identity.versionName} is up to date.")
                    return@launch
                }

                _state.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            phase = AppUpdatePhase.UPDATE_AVAILABLE,
                            available = candidate,
                            downloadPercent = 0,
                            verifiedApkPath = null,
                            verifiedSha256 = null,
                            verifiedSignerSha256 = null,
                            certificateCheck = null,
                            statusMessage = "Soundtrail ${candidate.versionName} is available.",
                            error = null
                        )
                    )
                }
                if (_state.value.appUpdate.autoDownloadEnabled && identity.storeLabel == null) {
                    downloadAndVerifyAppUpdate()
                } else if (manual) {
                    notify("Update available: Soundtrail ${candidate.versionName}.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "Couldn't check for updates right now."
                _state.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            phase = AppUpdatePhase.ERROR,
                            statusMessage = null,
                            error = msg
                        )
                    )
                }
                if (manual) notify(msg)
            }
        }
    }

    fun downloadAndVerifyAppUpdate() {
        val current = _state.value.appUpdate
        val candidate = current.available ?: return
        if (current.phase == AppUpdatePhase.DOWNLOADING || current.phase == AppUpdatePhase.VERIFYING) return

        val identity = appUpdater.readInstalledIdentity()
        _state.update {
            it.copy(
                appUpdate = it.appUpdate.copy(
                    phase = AppUpdatePhase.DOWNLOADING,
                    downloadPercent = 0,
                    statusMessage = "Downloading Soundtrail ${candidate.versionName}…",
                    error = null
                )
            )
        }
        viewModelScope.launch {
            try {
                val (apkFile, verified) = appUpdater.downloadAndVerify(
                    candidate = candidate,
                    identity = identity,
                    onProgress = { pct ->
                        _state.update { state ->
                            if (state.appUpdate.downloadPercent == pct) state
                            else state.copy(
                                appUpdate = state.appUpdate.copy(
                                    phase = if (pct >= 100) AppUpdatePhase.VERIFYING else AppUpdatePhase.DOWNLOADING,
                                    downloadPercent = pct,
                                    statusMessage = if (pct >= 100) {
                                        "Verifying SHA-256 digest & X.509 signing certificate…"
                                    } else {
                                        "Downloading Soundtrail ${candidate.versionName} ($pct%)…"
                                    }
                                )
                            )
                        }
                    }
                )
                val readyNote = when (verified.certificateCheck) {
                    CertificateCheck.MATCHES_INSTALLED ->
                        "Verified SHA-256 & X.509 release signature — ready to install."
                    CertificateCheck.UPGRADE_FROM_DEBUG_TO_RELEASE ->
                        "Verified new production release signature (one-time upgrade from debug key)."
                    CertificateCheck.MISMATCH_REFUSED ->
                        "Signature mismatch refused."
                }
                _state.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            phase = AppUpdatePhase.VERIFIED_READY,
                            downloadPercent = 100,
                            verifiedApkPath = apkFile.absolutePath,
                            verifiedSha256 = verified.apkSha256,
                            verifiedSignerSha256 = verified.signerCertSha256,
                            certificateCheck = verified.certificateCheck,
                            statusMessage = readyNote,
                            error = null
                        )
                    )
                }
                notify("Soundtrail ${candidate.versionName} verified and ready to install.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "Update verification failed."
                _state.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            phase = AppUpdatePhase.ERROR,
                            verifiedApkPath = null,
                            verifiedSha256 = null,
                            verifiedSignerSha256 = null,
                            certificateCheck = null,
                            statusMessage = null,
                            error = msg
                        )
                    )
                }
                notify(msg)
            }
        }
    }

    /**
     * Commits the verified APK to Android's `PackageInstaller`. Calls [onNeedsUnknownSources] when
     * the listener must first allow Soundtrail under "Install unknown apps".
     */
    fun installVerifiedAppUpdate(onNeedsUnknownSources: () -> Unit = {}) {
        val current = _state.value.appUpdate
        val path = current.verifiedApkPath ?: return
        val expectedSha = current.verifiedSha256 ?: return
        val certCheck = current.certificateCheck ?: return
        if (current.phase == AppUpdatePhase.INSTALLING) return

        _state.update {
            it.copy(
                appUpdate = it.appUpdate.copy(
                    phase = AppUpdatePhase.INSTALLING,
                    error = null,
                    statusMessage = "Handing verified package to Android PackageInstaller…"
                )
            )
        }
        viewModelScope.launch {
            when (val result = appUpdater.installVerifiedApk(File(path), expectedSha, certCheck)) {
                is InstallDispatch.CommittedToPackageInstaller -> Unit
                is InstallDispatch.NeedsUnknownSourcesPermission -> {
                    _state.update {
                        it.copy(
                            appUpdate = it.appUpdate.copy(
                                phase = AppUpdatePhase.VERIFIED_READY,
                                statusMessage = "Allow “Install unknown apps” for Soundtrail to finish updating."
                            )
                        )
                    }
                    onNeedsUnknownSources()
                }
                is InstallDispatch.Blocked -> {
                    _state.update {
                        it.copy(
                            appUpdate = it.appUpdate.copy(
                                phase = AppUpdatePhase.VERIFIED_READY,
                                error = result.reason
                            )
                        )
                    }
                    notify(result.reason)
                }
            }
        }
    }
}
