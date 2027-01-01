package mob5824.soundtrail.app

import android.Manifest
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import java.io.File
import mob5824.soundtrail.app.automation.LocationWatchService
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.data.PlaylistItem
import mob5824.soundtrail.app.integrations.DeviceApps
import mob5824.soundtrail.app.integrations.MusicLinkParser
import mob5824.soundtrail.app.location.DeviceLocation
import mob5824.soundtrail.app.ui.AppTheme
import mob5824.soundtrail.app.ui.AppUpdateActions
import mob5824.soundtrail.app.ui.AssistantActions
import mob5824.soundtrail.app.ui.InsightsActions
import mob5824.soundtrail.app.ui.ListsActions
import mob5824.soundtrail.app.ui.ManagedBackupControls
import mob5824.soundtrail.app.ui.Palette
import mob5824.soundtrail.app.ui.PlayerSheetActions
import mob5824.soundtrail.app.ui.SleepTimerActions
import mob5824.soundtrail.app.ui.SnowfallOverlay
import mob5824.soundtrail.app.ui.TasteQuizScreen
import mob5824.soundtrail.app.ui.PinDraft
import mob5824.soundtrail.app.ui.SoundtrailApp
import mob5824.soundtrail.app.ui.SoundtrailTheme
import mob5824.soundtrail.app.ui.TrailActions
import mob5824.soundtrail.app.voice.CarWakeWordService
import mob5824.soundtrail.app.voice.VoiceErrors
import mob5824.soundtrail.app.voice.VoiceInput
import mob5824.soundtrail.app.voice.VoicePreset
import mob5824.soundtrail.app.voice.VoiceSpeaker
import mob5824.soundtrail.app.widget.SoundtrailWidgetProvider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var model: MainViewModel
    private lateinit var apps: DeviceApps
    private var incomingDraft by mutableStateOf<PinDraft?>(null)
    private var resumeNonce by mutableStateOf(0)
    private var listsOpenSignal by mutableStateOf(0)

    /**
     * What to run once the device unlock has been confirmed.
     *
     * Held here rather than captured by the launcher, because the launcher has to be registered
     * before `onCreate` and cannot close over a lambda that does not exist yet. If the process is
     * recreated while the system's unlock screen is up, this is lost and nothing is shown when the
     * result comes back — which is the safe direction, and one more tap away.
     */
    private var pendingUnlockAction: (() -> Unit)? = null

    private val unlockLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val action = pendingUnlockAction
        pendingUnlockAction = null
        // Only a confirmed credential runs the action. A cancellation runs nothing and says
        // nothing: backing out of an unlock prompt is a decision, not a failure to report.
        if (result.resultCode == RESULT_OK) action?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Palette.background.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Palette.background.toArgb())
        )
        val provider = ViewModelProvider(this, ViewModelProvider.AndroidViewModelFactory.getInstance(application))
        model = provider[MainViewModel::class.java]
        apps = DeviceApps(this)
        if (savedInstanceState == null) handleIncoming(intent)

        setContent {
            val state by model.state.collectAsState()
            val permissionRequest = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                if (grants.values.any { it }) model.locate()
                else model.notify("Location not allowed. You can enter coordinates manually.")
            }
            val watchPermissions = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                val located = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
                    grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
                if (located) startWatch()
                else model.notify("Location permission is needed to watch for triggers.")
            }
            // Picking the user's own audio file for a playlist song (imported, plays offline).
            var importTarget by mutableStateOf<Pair<String, PlaylistItem>?>(null)
            val audioPicker = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                val (playlistId, item) = importTarget ?: return@rememberLauncherForActivityResult
                importTarget = null
                if (uri != null) model.attachLocalAudio(uri, playlistId, item.id)
            }
            val toggleWatch: (Boolean) -> Unit = { enable ->
                if (!enable) {
                    LocationWatchService.stop(this)
                    model.notify("Watch stopped. Automations stay saved but won't fire.")
                } else {
                    val needed = buildList {
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                    }.filter {
                        ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
                    }
                    if (needed.isEmpty()) startWatch() else watchPermissions.launch(needed.toTypedArray())
                }
            }
            val onLocate: () -> Unit = {
                if (DeviceLocation(this).hasPermission()) model.locate()
                else permissionRequest.launch(arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ))
            }
            // The microphone and the speaker are the activity's: it owns the permission, the
            // recognizer's lifetime, and the main thread both insist on. The view model only
            // holds the words.
            val voiceIn = remember { VoiceInput(this) }
            val speaker = remember { VoiceSpeaker(this, VoicePreset.fromKey(state.assistant.voicePresetKey)) }
            var speakerReady by remember { mutableStateOf(false) }
            LaunchedEffect(state.assistant.voicePresetKey) {
                speaker.setVoicePreset(VoicePreset.fromKey(state.assistant.voicePresetKey))
            }
            DisposableEffect(Unit) {
                speaker.onAvailabilityChanged { ready -> speakerReady = ready }
                onDispose {
                    voiceIn.release()
                    CarWakeWordService.resumeAfterManualMic(this@MainActivity)
                    speaker.shutdown()
                }
            }
            var permissionCheckNonce by remember { mutableStateOf(0) }
            val firstInstallPermissions = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                permissionCheckNonce++
                val hasLoc = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                    grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
                    DeviceLocation(this).hasPermission()
                if (hasLoc) model.locate()
            }
            val missingRuntimePermissions = remember(permissionCheckNonce) {
                mob5824.soundtrail.app.data.AppSettingsPolicy
                    .firstInstallRuntimePermissions(Build.VERSION.SDK_INT)
                    .filter { perm ->
                        ContextCompat.checkSelfPermission(this@MainActivity, perm) !=
                            PackageManager.PERMISSION_GRANTED
                    }
            }
            val requestAllRuntimePermissions: () -> Unit = {
                mob5824.soundtrail.app.data.AppSettingsStore(this@MainActivity)
                    .firstInstallPermissionsPrompted = true
                if (missingRuntimePermissions.isNotEmpty()) {
                    firstInstallPermissions.launch(missingRuntimePermissions.toTypedArray())
                }
            }
            val importPassportFile = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) model.importPassportFile(uri)
            }
            val sharePassportLink: (String) -> Unit = { link ->
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "My Soundtrail Passport")
                    putExtra(Intent.EXTRA_TEXT, link)
                }
                runCatching {
                    startActivity(Intent.createChooser(send, "Share Soundtrail Passport"))
                }.onFailure {
                    model.notify("No app available to share that Passport link.")
                }
            }
            val sharePassportFile: (String) -> Unit = { json ->
                runCatching {
                    val dir = File(cacheDir, "shares").apply { mkdirs() }
                    val file = File(dir, "soundtrail-passport.json")
                    file.writeText(json, Charsets.UTF_8)
                    val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_SUBJECT, "My Soundtrail Passport")
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(send, "Share Soundtrail Passport"))
                }.onFailure {
                    model.notify("Couldn't share the Passport file.")
                }
            }
            // Every answer the app decided to say out loud, as it is decided.
            LaunchedEffect(Unit) { model.speech.collect { line -> speaker.say(line) } }

            val listen: () -> Unit = {
                speaker.stop()
                if (!voiceIn.available) {
                    model.notify("This phone has no speech recognition available.")
                } else {
                    CarWakeWordService.pauseForManualMic(this)
                    voiceIn.start(
                        onPartial = { heard -> model.setAssistantListening(true, heard) },
                        onFinal = { heard ->
                            model.setAssistantListening(false, "")
                            CarWakeWordService.resumeAfterManualMic(this)
                            model.setAssistantInput(heard)
                            model.ask(heard)
                        },
                        onFailure = { sentence ->
                            model.setAssistantListening(false, "")
                            CarWakeWordService.resumeAfterManualMic(this)
                            model.notify(sentence)
                        }
                    )
                    model.setAssistantListening(true, "")
                }
            }
            val micPermission = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) listen()
                else model.notify("Microphone access is needed to listen. You can type instead.")
            }
            val toggleMic: () -> Unit = {
                when {
                    voiceIn.isListening -> voiceIn.stop()
                    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED -> listen()
                    else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            var startCarVoiceOnGrant by remember { mutableStateOf(true) }
            val carVoicePermissions = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                val hasMic = grants[Manifest.permission.RECORD_AUDIO] == true ||
                    CarWakeWordService.hasMicPermission(this)
                if (!hasMic) {
                    model.notify("Microphone access is needed for the “Sound Trail” Car Play wake word.")
                } else if (startCarVoiceOnGrant) {
                    if (CarWakeWordService.start(this)) {
                        model.notify("Car Play active — say “Sound Trail” or “SoundTrail” anytime.")
                    } else {
                        model.notify(VoiceErrors.unsupported())
                    }
                }
            }
            val toggleCarWakeWord: (Boolean) -> Unit = { enable ->
                if (!enable) {
                    CarWakeWordService.stop(this)
                    model.notify("Car Play wake word turned off.")
                } else if (!voiceIn.available) {
                    model.notify(VoiceErrors.unsupported())
                } else {
                    val needed = buildList {
                        if (!CarWakeWordService.hasMicPermission(this@MainActivity)) {
                            add(Manifest.permission.RECORD_AUDIO)
                        }
                        if (Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    if (needed.isEmpty()) {
                        if (CarWakeWordService.start(this)) {
                            model.notify("Car Play active — say “Sound Trail” or “SoundTrail” anytime.")
                        } else {
                            model.notify(VoiceErrors.unsupported())
                        }
                    } else {
                        startCarVoiceOnGrant = true
                        carVoicePermissions.launch(needed.toTypedArray())
                    }
                }
            }
            val setCarAutoStart: (Boolean) -> Unit = { enable ->
                model.setCarAutoStartWakeWord(enable)
                if (enable && !CarWakeWordService.hasMicPermission(this)) {
                    startCarVoiceOnGrant = false
                    val needed = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    carVoicePermissions.launch(needed.toTypedArray())
                }
            }

            // The backup file is chosen and written/read entirely through the system picker.
            val exportBackupLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/json")
            ) { uri -> if (uri != null) model.exportBackup(uri) }
            val importBackupLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri -> if (uri != null) model.importBackup(uri) }
            val unknownSourcesLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) {
                if (model.canInstallAppUpdates()) {
                    model.installVerifiedAppUpdate()
                }
            }
            val requestInstallVerifiedUpdate: () -> Unit = {
                model.installVerifiedAppUpdate(
                    onNeedsUnknownSources = {
                        runCatching {
                            unknownSourcesLauncher.launch(model.unknownSourcesSettingsIntent())
                        }.onFailure {
                            model.notify("Enable “Install unknown apps” for Soundtrail in Android Settings.")
                        }
                    }
                )
            }
            // The recovery key decrypts the whole synced library, so while it is on screen this
            // window is FLAG_SECURE: no screenshot, no screen recording, no thumbnail in recents.
            // It is cleared the moment the key is hidden and again on dispose, so leaving the
            // screen with the key showing cannot leave the rest of the app un-capturable.
            val recoveryKeyVisible = state.syncRecoveryKey != null
            DisposableEffect(recoveryKeyVisible) {
                if (recoveryKeyVisible) {
                    window.setFlags(
                        WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE
                    )
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
            }

            SoundtrailTheme(appTheme = state.appTheme) {
                LaunchedEffect(state.appTheme) {
                    val barColor = Palette.background.toArgb()
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(barColor),
                        navigationBarStyle = SystemBarStyle.dark(barColor)
                    )
                }
                Box(Modifier.fillMaxSize()) {
                    // The entry quiz stands in front of the app on a fresh install, and only then.
                    // It is dismissible, it writes nothing until Save, and skipping it leaves every
                    // mix exactly as it would have been — so it is a door, not a toll gate.
                    val taste = state.taste
                    if (taste.showing) {
                        val libraryArtists = remember(state.pins, state.playlists) {
                            (state.pins.map { it.artist } +
                                state.playlists.flatMap { list -> list.items.map { it.artist } })
                                .filter { it.isNotBlank() }
                        }
                        BackHandler { model.closeTasteQuiz() }
                        TasteQuizScreen(
                            initial = state.taste.answers,
                            entry = true,
                            onSave = model::saveTasteQuiz,
                            onDismiss = model::closeTasteQuiz,
                            libraryArtists = libraryArtists
                        )
                    } else {
                        SoundtrailApp(
                    state = state,
                    messages = model.messages,
                    incomingDraft = incomingDraft,
                    onIncomingConsumed = { incomingDraft = null },
                    openListsSignal = listsOpenSignal,
                    nowPlaying = model.player.state,
                    lists = ListsActions(
                        onToggleWatch = toggleWatch,
                        onNewPlaylist = { name, place -> model.createPlaylist(name, place) },
                        onSetPlaylistPlace = model::setPlaylistPlace,
                        onPlayPlaylist = model::playPlaylist,
                        onDeletePlaylist = model::deletePlaylist,
                        onAddSong = { playlistId, title, artist, url ->
                            model.addToPlaylist(playlistId, title, artist, url)
                        },
                        onRemoveSong = model::removePlaylistItem,
                        onPlaySong = ::playPlaylistItem,
                        onQueueSong = model::queuePlaylistItem,
                        onDownloadJellyfin = model::downloadJellyfinOffline,
                        onRemoveOfflineAudio = model::removeOfflineAudio,
                        onRemoveOfflineFile = model::removeStoredOfflineAudio,
                        onClearAllOfflineAudio = model::clearAllOfflineAudio,
                        onImportAudio = { playlistId, item ->
                            importTarget = playlistId to item
                            try {
                                audioPicker.launch(arrayOf("audio/*"))
                            } catch (e: Exception) {
                                importTarget = null
                                model.notify("No file picker is available on this device.")
                            }
                        },
                        onSaveRule = { rule -> model.saveAutomation(rule) },
                        onDeleteRule = model::deleteAutomation
                    ),
                    onLocate = onLocate,
                    onSearch = model::search,
                    onSelectSearchProvider = model::setSearchProvider,
                    onConnectJellyfin = model::connectJellyfin,
                    onDisconnectJellyfin = model::disconnectJellyfin,
                    onOpenJellyfin = { if (!apps.openWeb(model.jellyfinServerUrl())) model.notify("No browser found.") },
                    backupBusy = state.backupBusy,
                    onExportBackup = {
                        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                        try {
                            exportBackupLauncher.launch("soundtrail-backup-$stamp.json")
                        } catch (e: Exception) {
                            model.notify("No file picker is available on this device.")
                        }
                    },
                    onImportBackup = {
                        try {
                            importBackupLauncher.launch(
                                arrayOf("application/json", "text/plain", "application/octet-stream")
                            )
                        } catch (e: Exception) {
                            model.notify("No file picker is available on this device.")
                        }
                    },
                    managedBackups = ManagedBackupControls(
                        status = state.managedBackups,
                        onBackupNow = model::backupLocalNow,
                        onRestore = model::restoreManagedBackup,
                        onToggleEnabled = model::setManagedBackupsEnabled,
                        onDeleteAll = model::deleteManagedBackups
                    ),
                    onCreateCloudSyncAccount = model::createCloudSyncAccount,
                    onSignInCloudSync = model::signInCloudSync,
                    onUnlockCloudSync = model::unlockCloudSync,
                    onSyncCloudData = model::syncCloudData,
                    // Re-displaying a *stored* key is gated on this device's own unlock. The key
                    // shown once at account creation is not: nobody has had a chance to save it
                    // yet, and putting a prompt in front of that would be a way to lose it.
                    onShowCloudRecoveryKey = {
                        requireUnlock("your saved recovery key") { model.showCloudRecoveryKey() }
                    },
                    onCopyRecoveryKey = ::copyRecoveryKey,
                    onForgetCloudRecoveryKey = model::forgetCloudRecoveryKey,
                    onDismissCloudRecoveryKey = model::dismissCloudRecoveryKey,
                    onSetCloudSyncAutoEnabled = model::setCloudSyncAutoEnabled,
                    onLoadSyncSessions = model::loadSyncSessions,
                    onSignOutSyncSession = model::signOutSyncSession,
                    onChangeSyncPassword = model::changeSyncPassword,
                    onRepushSyncJournal = model::repushSyncJournal,
                    onDisconnectCloudSync = model::disconnectCloudSync,
                    onDeleteCloudSyncAccount = model::deleteCloudSyncAccount,
                    onSetListenBrainzEnabled = model::setListenBrainzEnabled,
                    onSetListenBrainzNowPlaying = model::setListenBrainzNowPlaying,
                    onSaveListenBrainzToken = model::saveListenBrainzToken,
                    onClearListenBrainzPending = model::clearListenBrainzPending,
                    onDisconnectListenBrainz = model::disconnectListenBrainz,
                    onSetShowAlbumCovers = model::setShowAlbumCovers,
                    onSetChristmasTheme = model::setChristmasThemeEnabled,
                    onSetAppTheme = model::setAppTheme,
                    onSetChristmasSnowfall = model::setChristmasSnowfallEnabled,
                    onAnswerChristmasPrompt = model::answerChristmasPrompt,
                    onDismissFirstInstallSetup = model::dismissFirstInstallSetup,
                    onSetHomeHere = model::setHomeFromCurrentLocation,
                    missingPermissionsCount = missingRuntimePermissions.size,
                    onRequestAllPermissions = requestAllRuntimePermissions,
                    batteryUnrestricted = remember(resumeNonce) {
                        DeviceApps(this@MainActivity).isBatteryUnrestricted()
                    },
                    onOpenBatterySettings = {
                        if (!DeviceApps(this@MainActivity).openAppBatterySettings()) {
                            model.notify("Open Android Settings → Apps → Soundtrail → App battery usage → Unrestricted.")
                        }
                    },
                    onDismissReleaseNotes = model::dismissReleaseNotes,
                    onOpenReleaseNotes = model::openReleaseNotes,
                    onSharePassportLink = sharePassportLink,
                    onSharePassportFile = sharePassportFile,
                    onImportPassportText = { text -> model.importPassportText(text) },
                    onPickPassportFile = {
                        importPassportFile.launch(arrayOf("application/json", "text/plain", "*/*"))
                    },
                    onSetYouTubePreferredClient = model::setYouTubePreferredClient,
                    onSetPinArrivalAlerts = model::setPinArrivalAlerts,
                    onTogglePinAutoPlay = model::togglePinAutoPlay,
                    onAnswerArrivalPrompt = model::answerArrivalPrompt,
                    onSaveHomePlace = model::saveHomePlace,
                    onClearHomePlace = model::clearHomePlace,
                    onSetTimeRulesOnlyAtHome = model::setTimeRulesOnlyAtHome,
                    onTogglePlayback = model::togglePlayback,
                    onStopPlayback = model::stopPlayback,
                    onPlay = ::play,
                    onPlayPinGroup = model::playPinGroup,
                    onMap = ::showMap,
                    onDelete = model::deletePin,
                    // Every search result is a song on the listener's own server, so a tap plays
                    // it here through the same player as everything else. Nothing is handed off.
                    onPlayTrack = model::playTrackResult,
                    onQueueTrack = model::queueTrackResult,
                    assistant = AssistantActions(
                        onInput = model::setAssistantInput,
                        onAsk = { text -> model.ask(text) },
                        onMic = toggleMic,
                        onSetSpeakReplies = model::setAssistantSpeakReplies,
                        onSelectVoicePreset = model::setAssistantVoicePreset,
                        onPreviewVoicePreset = { key -> speaker.preview(VoicePreset.fromKey(key)) },
                        onPlayHit = model::playAssistantHit,
                        onToggleCarWakeWord = toggleCarWakeWord,
                        onPauseResumeCarWakeWord = { paused -> CarWakeWordService.setPaused(this@MainActivity, paused) },
                        onSetCarAutoStartWakeWord = setCarAutoStart,
                        micAvailable = voiceIn.available,
                        speakerAvailable = speakerReady
                    ),
                    trails = TrailActions(
                        onCreateTrail = model::createTrail,
                        onDeleteTrail = model::deleteTrail,
                        onSelectTrail = model::selectTrail,
                        onPlayTrail = { id -> model.playTrail(id, reversed = false) },
                        onPlayTrailReversed = { id -> model.playTrail(id, reversed = true) },
                        onPlayLegPlaylist = model::playPlaylist,
                        onPlayTrailLeg = model::playTrailLeg,
                        onSetBetweenPinsPlaylist = model::setBetweenPinsPlaylist,
                        onToggleWalkMode = model::toggleTrailWalkMode
                    ),
                    sleepTimer = SleepTimerActions(
                        state = model.sleepTimer,
                        onSelectMinutes = model::setSleepTimerMinutes,
                        onEndOfTrack = model::setSleepTimerEndOfTrack,
                        onCancel = model::cancelSleepTimer
                    ),
                    playerSheet = PlayerSheetActions(
                        queueState = model.queueState,
                        onTogglePlay = model::togglePlayback,
                        onStop = model::stopPlayback,
                        onSkipNext = model::skipToNext,
                        onSkipPrevious = model::skipToPrevious,
                        onSeekTo = model::seekTo,
                        onToggleShuffle = model::toggleShuffle,
                        onCycleRepeat = model::cycleRepeatMode,
                        onJumpToIndex = model::jumpToQueueIndex,
                        onMoveItem = model::moveQueueItem,
                        onRemoveItem = model::removeFromQueue,
                        onPinCurrentSong = {
                            if (!model.quickPinCurrentSong()) {
                                val currentTrack = model.currentTrackForQuickPin()
                                val loc = model.state.value.location
                                incomingDraft = PinDraft(
                                    title = currentTrack?.first.orEmpty(),
                                    artist = currentTrack?.second.orEmpty(),
                                    url = currentTrack?.third.orEmpty(),
                                    lat = loc?.latitude,
                                    lon = loc?.longitude
                                )
                                if (DeviceLocation(this@MainActivity).hasPermission()) model.locate()
                            }
                        },
                        onAddCurrentSongToPlaylist = model::addCurrentSongToPlaylist,
                        onCreatePlaylist = { name -> model.createPlaylist(name) },
                        onOpenSleepTimer = {}
                    ),
                    insights = InsightsActions(
                        buildRecap = model::buildListeningRecap,
                        onClearPlayHistory = model::clearPlayHistory,
                        onSetShareAnonymousAnalytics = model::setShareAnonymousAnalytics
                    ),
                    onSavePin = model::addPin,
                    onSearchYouTubeMusic = model::searchYouTubeSongs,
                    onSearchYouTubeAlbums = model::searchYouTubeAlbums,
                    onSearchYouTubePinPlaylists = model::searchYouTubePinPlaylists,
                    onLoadYouTubeAlbumTracks = model::loadYouTubeAlbumTracks,
                    onLoadYouTubePlaylistTracks = model::loadYouTubePlaylistTracks,
                    onSearchAddresses = model::searchAddresses,
                    onNotice = model::notify,
                    onPlaylistQueryChange = model::setPlaylistQuery,
                    onSelectPlaylistScope = model::setPlaylistScope,
                    onSearchPlaylists = { q -> model.searchYouTubePlaylists(q) },
                    onPlayCommunityPlaylist = model::playYouTubePlaylist,
                    onOpenPlaylistPreview = model::openYouTubePlaylistPreview,
                    onClosePlaylistPreview = model::closeYouTubePlaylistPreview,
                    onImportPlaylist = model::importYouTubePlaylist,
                    onClearPlaylistSearch = model::clearYouTubePlaylistSearch,
                    onOpenTasteQuiz = model::openTasteQuiz,
                    onClearTasteQuiz = model::clearTasteQuiz,
                    onDismissTasteQuiz = model::closeTasteQuiz,
                    onSaveTasteQuiz = model::saveTasteQuiz,
                    onSelectFilter = model::setSearchFilter,
                    onOpenCollection = model::openJellyfinCollection,
                    appUpdateActions = AppUpdateActions(
                        onCheckForUpdates = { model.checkForAppUpdate(manual = true) },
                        onDownloadAndVerify = model::downloadAndVerifyAppUpdate,
                        onInstallVerified = requestInstallVerifiedUpdate,
                        onSetAutoCheck = model::setAutoCheckUpdates,
                        onSetAutoDownload = model::setAutoDownloadUpdates
                    )
                )
                    }
                    SnowfallOverlay(
                        enabled = state.appTheme == AppTheme.CHRISTMAS && state.christmasSnowfallEnabled,
                        modifier = Modifier.fillMaxSize(),
                        flakeCount = 34
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeNonce++
        if (::model.isInitialized) model.refreshDeviceStatus()
    }

    // Deliberately no stopPlayback() in onDestroy: Jellyfin streaming now continues in the
    // background under PlaybackService's notification. The bar's Stop button, the
    // notification's Stop action, or disconnecting the server ends it.

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncoming(intent)
    }

    private fun startWatch() {
        LocationWatchService.start(this)
        model.notify("Arrival watch active. You'll get a notification when you arrive at a pin — or auto-play for pre-approved pins.")
    }

    private fun handleIncoming(intent: Intent?) {
        if (intent?.getBooleanExtra(CarWakeWordService.EXTRA_START_CAR_VOICE, false) == true) {
            if (CarWakeWordService.start(this, fromCarConnection = true)) {
                model.notify("Car Play active — say “Sound Trail” or “SoundTrail” anytime.")
            }
            clearHandledIntent()
            return
        }
        if (intent?.hasExtra(LocationWatchService.EXTRA_OPEN_LISTS) == true) listsOpenSignal++
        intent?.getStringExtra(LocationWatchService.EXTRA_ARRIVAL_PROMPT_PIN_ID)?.let { pinId ->
            model.openArrivalPromptForPin(pinId)
            clearHandledIntent()
        }
        intent?.getStringExtra(LocationWatchService.EXTRA_PLAY_PLAYLIST)?.let { playlistId ->
            listsOpenSignal++
            val first = model.state.value.playlists.find { it.id == playlistId }?.items?.firstOrNull()
            if (first == null) model.notify("That playlist is empty or missing.")
            else playPlaylistItem(first)
        }
        if (intent?.action == SoundtrailWidgetProvider.ACTION_PLAY_TASTE) {
            model.playTasteFromShortcut()
            clearHandledIntent()
            return
        }
        if (intent?.action == Intent.ACTION_VIEW &&
            intent.data?.scheme.equals("soundtrail", ignoreCase = true) &&
            intent.data?.host.equals("passport", ignoreCase = true)
        ) {
            model.importPassportText(intent.data.toString())
            clearHandledIntent()
            return
        }
        if (intent?.action == SoundtrailWidgetProvider.ACTION_QUICK_PIN) {
            val currentTrack = model.currentTrackForQuickPin()
            val loc = model.state.value.location
            incomingDraft = PinDraft(
                title = currentTrack?.first.orEmpty(),
                artist = currentTrack?.second.orEmpty(),
                url = currentTrack?.third.orEmpty(),
                lat = loc?.latitude,
                lon = loc?.longitude
            )
            if (DeviceLocation(this).hasPermission()) model.locate()
            clearHandledIntent()
            return
        }
        // No authorization redirect is caught here any more: the browser sign-in flows that
        // needed an app.soundtrail:// deep link belonged to the removed streaming services.
        // What is left is a shared piece of text, which can still start a pin.
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            if (!model.importShareText(text)) {
                val link = MusicLinkParser.fromText(text)
                if (link != null) incomingDraft = PinDraft(url = link.url)
                else model.notify("That shared text is not a song or share card this app can use. Pick a song from YouTube Music or your Jellyfin server instead.")
            }
            clearHandledIntent()
        }
    }

    private fun clearHandledIntent() {
        // Avoid consuming a share intent a second time on activity recreation.
        setIntent(Intent(this, MainActivity::class.java).apply { action = Intent.ACTION_MAIN })
    }

    /**
     * Runs [action] only after the listener has unlocked this device.
     *
     * The PIN, pattern or password the listener already set, on the system's own confirm-credential
     * screen, which offers an enrolled biometric first on a device that has one. This is the gate on
     * re-displaying a stored recovery key: the
     * key decrypts the entire synced library, so "the app happened to be open" is not sufficient
     * authority to read it out, and a phone handed to somebody else must not become a way to copy
     * it.
     *
     * A device with no screen lock at all fails **closed**. There is nothing to authenticate
     * against, so the key is not shown and the listener is told what to set up; showing it anyway
     * would make the gate decorative.
     *
     * This is the platform's own confirm-device-credential screen through [KeyguardManager], not
     * `androidx.biometric`. The library would do the same job but drags in a `FragmentActivity`
     * base class and an AppCompat theme parent, and this app adds no dependency for it: what the
     * gate has to prove is that the person holding the phone is the person who locked it, and the
     * keyguard proves exactly that, with the biometric the listener enrolled offered first on a
     * device that has one.
     */
    private fun requireUnlock(what: String, action: () -> Unit) {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isDeviceSecure) {
            model.notify(
                "This device has no screen lock, so $what cannot be shown again here. Set a PIN, " +
                    "pattern or password in Android's settings, or use the copy you saved when the " +
                    "account was created."
            )
            return
        }
        val prompt = keyguard.createConfirmDeviceCredentialIntent(
            "Unlock Soundtrail",
            "Confirm it is you to show $what."
        )
        if (prompt == null) {
            // No credential to confirm against, so the key is not shown: a gate that opens itself
            // when it cannot be locked is not a gate.
            model.notify("This device cannot ask for its unlock, so $what cannot be shown again here.")
            return
        }
        pendingUnlockAction = action
        unlockLauncher.launch(prompt)
    }

    /**
     * Copies the recovery key as a *sensitive* clipboard item, then clears it again.
     *
     * On Android 13 and later `EXTRA_IS_SENSITIVE` is what keeps the system from showing the key in
     * the clipboard preview and tells whatever reads it next what it is holding. Below 13 there is
     * no such flag, so the copy still works and the delayed clear is the only protection available
     * — hence "where Android allows it" in the wording the listener sees.
     *
     * The clear is best-effort and has to be: Android 10 and later refuse clipboard writes from an
     * app that is not in focus, so a listener who switches to their password manager before the
     * minute is up keeps the key, which is what they were doing. It is attempted only when the clip
     * still holds this exact key, so it can never overwrite something copied afterwards.
     */
    private fun copyRecoveryKey(key: String) {
        val clipboard = getSystemService(ClipboardManager::class.java)
        if (clipboard == null) {
            model.notify("This device has no clipboard to copy to.")
            return
        }
        val clip = ClipData.newPlainText("Soundtrail recovery key", key)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                clip.description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
        }
        clipboard.setPrimaryClip(clip)
        model.notify("Recovery key copied. Save it somewhere private — it leaves the clipboard in a minute.")
        window.decorView.postDelayed({
            runCatching {
                val current = clipboard.primaryClip
                    ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
                if (current == key) clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }, CLIPBOARD_CLEAR_AFTER_MS)
    }

    /** All music now plays directly in the app via the unified player. */
    private fun play(pin: MusicPin) {
        model.playPin(pin)
    }

    /** Plays directly in-app: a song from the listener's Jellyfin server, or an attached file. */
    private fun playPlaylistItem(item: PlaylistItem) {
        model.playPlaylistItemUnified(item)
    }

    private fun showMap(point: GeoPoint) {
        if (!apps.showOnMap(point)) model.notify("No maps app or browser found.")
    }

    private companion object {
        /** How long a copied recovery key stays on the clipboard before the clear is attempted. */
        const val CLIPBOARD_CLEAR_AFTER_MS = 60_000L
    }
}
