package mob5824.soundtrail.app.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mob5824.soundtrail.app.MainActivity
import mob5824.soundtrail.app.R
import mob5824.soundtrail.app.assistant.AssistantAnswer
import mob5824.soundtrail.app.assistant.AssistantHit
import mob5824.soundtrail.app.assistant.AssistantLibrary
import mob5824.soundtrail.app.assistant.AssistantParser
import mob5824.soundtrail.app.assistant.LocationMoodMapper
import mob5824.soundtrail.app.assistant.PlacePlaylistMatcher
import mob5824.soundtrail.app.assistant.TasteAskRanker
import mob5824.soundtrail.app.assistant.toQueueEntry
import mob5824.soundtrail.app.automation.AutomationStore
import mob5824.soundtrail.app.data.AppAnalyticsStore
import mob5824.soundtrail.app.data.AppMetricKey
import mob5824.soundtrail.app.data.AppSettingsStore
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.data.PinStore
import mob5824.soundtrail.app.data.PlaylistStore
import mob5824.soundtrail.app.data.SoundTrailLogic
import mob5824.soundtrail.app.data.TrailStore
import mob5824.soundtrail.app.integrations.JellyfinService
import mob5824.soundtrail.app.integrations.MusicLinkParser
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.integrations.TrackResult
import mob5824.soundtrail.app.integrations.YouTubeMusicCollection
import mob5824.soundtrail.app.integrations.YouTubeMusicPlaylistScope
import mob5824.soundtrail.app.integrations.YouTubeMusicRef
import mob5824.soundtrail.app.integrations.YouTubeMusicService
import mob5824.soundtrail.app.location.DeviceLocation
import mob5824.soundtrail.app.mood.MoodCandidate
import mob5824.soundtrail.app.mood.MoodContext
import mob5824.soundtrail.app.mood.MoodEngine
import mob5824.soundtrail.app.mood.MoodMixer
import mob5824.soundtrail.app.playback.LibraryMedia
import mob5824.soundtrail.app.playback.PlaybackHub
import mob5824.soundtrail.app.playback.QueueEntry
import mob5824.soundtrail.app.playback.RepeatMode
import mob5824.soundtrail.app.taste.TasteStore
import java.util.Locale
import java.util.UUID

/**
 * Emitted whenever Car Play wake-word mode answers a spoken request so an open UI can mirror the
 * question, reply, hits, and any hands-free pin additions.
 */
internal data class CarWakeAnswerEvent(
    val question: String,
    val reply: String,
    val hits: List<AssistantHit> = emptyList(),
    val pinsChanged: Boolean = false
)

/**
 * Opt-in `microphone` foreground service for hands-free Car Play wake-word listening.
 *
 * While active, a persistent notification is always shown with one-tap **Pause** / **Resume** and
 * **Turn off** controls. Speech recognition uses Android's on-device recognizer when available on
 * Android 12+, falling back to the device's configured `SpeechRecognizer` with offline preference.
 * Only phrases preceded by `"Sound Trail"` or `"SoundTrail"` (or spoken during the 10-second armed
 * window right after saying `"Sound Trail"`) trigger any action.
 */
class CarWakeWordService : Service() {

    companion object {
        const val ACTION_START = "app.soundtrail.carvoice.START"
        const val ACTION_START_FROM_CAR = "app.soundtrail.carvoice.START_FROM_CAR"
        const val ACTION_STOP = "app.soundtrail.carvoice.STOP"
        const val ACTION_PAUSE = "app.soundtrail.carvoice.PAUSE"
        const val ACTION_RESUME = "app.soundtrail.carvoice.RESUME"
        const val ACTION_PAUSE_MANUAL_MIC = "app.soundtrail.carvoice.PAUSE_MANUAL_MIC"
        const val ACTION_RESUME_MANUAL_MIC = "app.soundtrail.carvoice.RESUME_MANUAL_MIC"

        const val EXTRA_START_CAR_VOICE = "start_car_voice"

        private const val CHANNEL_ID = "soundtrail_car_voice"
        private const val READY_PROMPT_CHANNEL_ID = "soundtrail_car_voice_ready"
        private const val NOTIFICATION_ID = 43
        private const val READY_PROMPT_NOTIFICATION_ID = 44

        private val _status = MutableStateFlow(CarWakeStatus())
        internal val status = _status.asStateFlow()

        private val _events = MutableSharedFlow<CarWakeAnswerEvent>(extraBufferCapacity = 8)
        internal val events = _events.asSharedFlow()

        fun hasMicPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

        fun start(context: Context, fromCarConnection: Boolean = false): Boolean {
            if (!hasMicPermission(context)) return false
            if (!SpeechRecognizer.isRecognitionAvailable(context)) return false
            val action = if (fromCarConnection) ACTION_START_FROM_CAR else ACTION_START
            val intent = Intent(context.applicationContext, CarWakeWordService::class.java)
                .setAction(action)
            return try {
                context.applicationContext.startService(intent)
                cancelReadyPrompt(context)
                true
            } catch (_: Exception) {
                false
            }
        }

        fun stop(context: Context) {
            cancelReadyPrompt(context)
            runCatching {
                context.applicationContext.stopService(
                    Intent(context.applicationContext, CarWakeWordService::class.java)
                )
            }
            _status.value = CarWakeStatus()
        }

        fun setPaused(context: Context, paused: Boolean) {
            if (!_status.value.active) return
            val action = if (paused) ACTION_PAUSE else ACTION_RESUME
            runCatching {
                context.applicationContext.startService(
                    Intent(context.applicationContext, CarWakeWordService::class.java)
                        .setAction(action)
                )
            }
        }

        fun pauseForManualMic(context: Context) {
            if (!_status.value.active) return
            runCatching {
                context.applicationContext.startService(
                    Intent(context.applicationContext, CarWakeWordService::class.java)
                        .setAction(ACTION_PAUSE_MANUAL_MIC)
                )
            }
        }

        fun resumeAfterManualMic(context: Context) {
            if (!_status.value.active) return
            runCatching {
                context.applicationContext.startService(
                    Intent(context.applicationContext, CarWakeWordService::class.java)
                        .setAction(ACTION_RESUME_MANUAL_MIC)
                )
            }
        }

        /**
         * Called when a trusted Android Auto host connects to [mob5824.soundtrail.app.auto.SoundtrailAutoService].
         *
         * Honors the listener's opt-in `carAutoStartWakeWord` preference: starts immediately if
         * allowed, or posts a one-tap notification when Android 14+ requires foreground activity
         * confirmation for a microphone foreground service.
         */
        fun onCarConnected(context: Context) {
            val appCtx = context.applicationContext
            if (_status.value.active) return
            val settings = AppSettingsStore(appCtx)
            if (!settings.carAutoStartWakeWord) return
            if (!hasMicPermission(appCtx) || !SpeechRecognizer.isRecognitionAvailable(appCtx)) return
            if (!start(appCtx, fromCarConnection = true)) {
                postReadyPrompt(appCtx)
            }
        }

        fun onCarDisconnected(context: Context) {
            cancelReadyPrompt(context)
            if (!_status.value.active) return
            runCatching {
                context.applicationContext.startService(
                    Intent(context.applicationContext, CarWakeWordService::class.java)
                        .setAction(ACTION_STOP)
                        .putExtra(EXTRA_ONLY_IF_CAR_OWNED, true)
                )
            }
        }

        private const val EXTRA_ONLY_IF_CAR_OWNED = "only_if_car_owned"

        private fun ensureChannels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Car Play wake word",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Hands-free “Sound Trail” wake-word listening for Car Play"
                    setSound(null, null)
                    enableVibration(false)
                }
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    READY_PROMPT_CHANNEL_ID,
                    "Car Play quick start",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "One-tap prompt to activate Car Play wake word when Android Auto connects"
                }
            )
        }

        private fun postReadyPrompt(context: Context) {
            ensureChannels(context)
            val openIntent = PendingIntent.getActivity(
                context,
                51,
                Intent(context, MainActivity::class.java)
                    .putExtra(EXTRA_START_CAR_VOICE, true)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, READY_PROMPT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_soundtrail_notification)
                .setContentTitle("Car Play ready")
                .setContentText("Tap to turn on “Sound Trail” hands-free wake word.")
                .setContentIntent(openIntent)
                .setAutoCancel(true)
                .build()
            runCatching {
                context.getSystemService(NotificationManager::class.java)
                    ?.notify(READY_PROMPT_NOTIFICATION_ID, notification)
            }
        }

        private fun cancelReadyPrompt(context: Context) {
            runCatching {
                context.getSystemService(NotificationManager::class.java)
                    ?.cancel(READY_PROMPT_NOTIFICATION_ID)
            }
        }
    }

    private data class CommandOutcome(
        val reply: String,
        val hits: List<AssistantHit> = emptyList(),
        val pinsChanged: Boolean = false,
        val stopServiceAfterReply: Boolean = false
    )

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var hub: PlaybackHub
    private lateinit var pins: PinStore
    private lateinit var playlists: PlaylistStore
    private lateinit var automations: AutomationStore
    private lateinit var trails: TrailStore
    private lateinit var appSettings: AppSettingsStore
    private lateinit var jellyfin: JellyfinService
    private lateinit var youTubeMusic: YouTubeMusicService
    private lateinit var tasteStore: TasteStore
    private lateinit var locationReader: DeviceLocation
    private lateinit var speaker: VoiceSpeaker

    private var recognizer: SpeechRecognizer? = null
    private var usingOnDeviceRecognizer = false
    private var generation = 0
    private var listening = false
    private var userPaused = false
    private var manualMicPaused = false
    private var speakingReply = false
    private var processingCommand = false
    private var startedManually = false
    private var armedUntilMs = 0L
    private var consecutiveFailures = 0
    private var lastNotifiedSignature: String? = null

    private val restartRunnable = Runnable { startListenCycle() }
    private val disarmRunnable = Runnable { expireArmedWindowIfNeeded() }

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
        hub = PlaybackHub.shared(this)
        pins = PinStore(this)
        playlists = PlaylistStore(this)
        automations = AutomationStore(this)
        trails = TrailStore(this)
        appSettings = AppSettingsStore(this)
        jellyfin = JellyfinService(this)
        youTubeMusic = YouTubeMusicService(this)
        tasteStore = TasteStore(this)
        locationReader = DeviceLocation(this)
        speaker = VoiceSpeaker(this, VoicePreset.fromKey(appSettings.voicePresetKey))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            val onlyCar = intent.getBooleanExtra(EXTRA_ONLY_IF_CAR_OWNED, false)
            if (!onlyCar || !startedManually) {
                stopEverything()
                return START_NOT_STICKY
            }
            return START_NOT_STICKY
        }

        if (!hasMicPermission(this)) {
            stopEverything()
            return START_NOT_STICKY
        }

        if (action == ACTION_START || action == null) {
            startedManually = true
        }

        if (!startInForeground()) {
            stopEverything()
            return START_NOT_STICKY
        }

        when (action) {
            ACTION_PAUSE -> {
                userPaused = true
                disarm()
                cancelListenCycle()
                publishState(CarWakePhase.PAUSED, partial = "")
            }
            ACTION_RESUME -> {
                userPaused = false
                if (!manualMicPaused && !processingCommand && !speakingReply) {
                    publishState(CarWakePhase.STANDBY, partial = "", error = null)
                    scheduleNextListen(80L)
                }
            }
            ACTION_PAUSE_MANUAL_MIC -> {
                manualMicPaused = true
                disarm()
                cancelListenCycle()
                publishState(CarWakePhase.PAUSED, partial = "")
            }
            ACTION_RESUME_MANUAL_MIC -> {
                manualMicPaused = false
                if (!userPaused && !processingCommand && !speakingReply) {
                    publishState(CarWakePhase.STANDBY, partial = "")
                    scheduleNextListen(150L)
                }
            }
            else -> {
                userPaused = false
                manualMicPaused = false
                if (!listening && !processingCommand && !speakingReply) {
                    publishState(
                        if (isArmed()) CarWakePhase.ARMED else CarWakePhase.STANDBY,
                        partial = "",
                        error = null
                    )
                    scheduleNextListen(50L)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        generation++
        listening = false
        armedUntilMs = 0L
        if (::hub.isInitialized) hub.setVoiceDucked(false)
        destroyRecognizer()
        if (::speaker.isInitialized) speaker.shutdown()
        scope.cancel()
        _status.value = CarWakeStatus()
        super.onDestroy()
    }

    private fun startInForeground(): Boolean {
        val initial = _status.value.let {
            if (it.active) it else it.copy(active = true, phase = CarWakePhase.STANDBY)
        }
        _status.value = initial
        runCatching {
            getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        }
        return true
    }

    private fun isArmed(): Boolean =
        armedUntilMs > 0L && SystemClock.elapsedRealtime() < armedUntilMs

    private fun armWindow() {
        armedUntilMs = SystemClock.elapsedRealtime() + CarWakeWordPolicy.ARMED_WINDOW_MS
        hub.setVoiceDucked(true)
        main.removeCallbacks(disarmRunnable)
        main.postDelayed(disarmRunnable, CarWakeWordPolicy.ARMED_WINDOW_MS + 60L)
    }

    private fun disarm() {
        armedUntilMs = 0L
        main.removeCallbacks(disarmRunnable)
        if (!speakingReply && !processingCommand) {
            hub.setVoiceDucked(false)
        }
    }

    private fun expireArmedWindowIfNeeded() {
        if (!isArmed() && _status.value.phase == CarWakePhase.ARMED && !processingCommand) {
            armedUntilMs = 0L
            hub.setVoiceDucked(false)
            publishState(CarWakePhase.STANDBY, partial = "")
        }
    }

    private fun scheduleNextListen(delayMs: Long) {
        main.removeCallbacks(restartRunnable)
        if (userPaused || manualMicPaused || processingCommand || speakingReply) return
        main.postDelayed(restartRunnable, delayMs.coerceAtLeast(0L))
    }

    private fun cancelListenCycle() {
        main.removeCallbacks(restartRunnable)
        generation++
        listening = false
        runCatching { recognizer?.cancel() }
    }

    private fun destroyRecognizer() {
        val existing = recognizer ?: return
        recognizer = null
        runCatching { existing.destroy() }
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        recognizer?.let { return it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(this) }.getOrDefault(false)
        ) {
            val onDevice = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(this) }.getOrNull()
            if (onDevice != null) {
                usingOnDeviceRecognizer = true
                recognizer = onDevice
                return onDevice
            }
        }
        usingOnDeviceRecognizer = false
        val standard = runCatching { SpeechRecognizer.createSpeechRecognizer(this) }.getOrNull()
        recognizer = standard
        return standard
    }

    private fun startListenCycle() {
        if (userPaused || manualMicPaused || processingCommand || speakingReply || listening) return
        if (!hasMicPermission(this)) {
            stopEverything()
            return
        }
        expireArmedWindowIfNeeded()
        val engine = ensureRecognizer()
        if (engine == null) {
            publishState(CarWakePhase.PAUSED, partial = "", error = VoiceErrors.unsupported())
            return
        }
        val token = ++generation
        listening = true
        val armed = isArmed()
        publishState(
            phase = if (armed) CarWakePhase.ARMED else CarWakePhase.STANDBY,
            partial = if (armed) _status.value.partialTranscript else ""
        )
        engine.setRecognitionListener(buildListener(token))
        val listenIntent = buildRecognizerIntent(armed)
        runCatching { engine.startListening(listenIntent) }.onFailure {
            listening = false
            destroyRecognizer()
            consecutiveFailures++
            val retryMs = (1_200L * consecutiveFailures).coerceAtMost(6_000L)
            scheduleNextListen(retryMs)
        }
    }

    private fun buildRecognizerIntent(armed: Boolean): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            val silenceMs = if (armed) 1_700L else 2_400L
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs)
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                silenceMs - 400L
            )
        }

    private fun buildListener(token: Int): RecognitionListener = object : RecognitionListener {
        private fun live(): Boolean = token == generation

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            if (!live()) return
            val candidates = candidatesOf(partialResults)
            val heard = candidates.firstOrNull { CarWakeWordPolicy.containsWakeWord(it) }
                ?: candidates.firstOrNull()
                ?: return
            if (isArmed() || CarWakeWordPolicy.containsWakeWord(heard)) {
                hub.setVoiceDucked(true)
                publishState(CarWakePhase.ARMED, partial = heard, error = null)
            }
        }

        override fun onResults(results: Bundle?) {
            if (!live()) return
            generation++
            listening = false
            consecutiveFailures = 0

            val candidates = candidatesOf(results)
            val armed = isArmed()
            var chosenMatch: WakeWordMatch = WakeWordMatch.Ignored
            for (phrase in candidates) {
                val evaluated = CarWakeWordPolicy.evaluateUtterance(phrase, armed = armed)
                if (evaluated !is WakeWordMatch.Ignored) {
                    chosenMatch = evaluated
                    break
                }
            }

            when (val match = chosenMatch) {
                is WakeWordMatch.Ignored -> {
                    if (!isArmed()) {
                        hub.setVoiceDucked(false)
                        publishState(CarWakePhase.STANDBY, partial = "")
                    }
                    scheduleNextListen(180L)
                }
                is WakeWordMatch.WakeOnly -> {
                    armWindow()
                    publishState(CarWakePhase.ARMED, partial = "Listening…", error = null)
                    scheduleNextListen(120L)
                }
                is WakeWordMatch.Cancelled -> {
                    disarm()
                    publishState(CarWakePhase.STANDBY, partial = "")
                    scheduleNextListen(200L)
                }
                is WakeWordMatch.Command -> {
                    disarm()
                    handleWakeCommand(match.request)
                }
            }
        }

        override fun onError(error: Int) {
            if (!live()) return
            generation++
            listening = false

            if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                consecutiveFailures = 0
                if (!isArmed()) {
                    hub.setVoiceDucked(false)
                    publishState(CarWakePhase.STANDBY, partial = "")
                }
                scheduleNextListen(250L)
                return
            }

            consecutiveFailures++
            if (error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                destroyRecognizer()
            }
            val delayMs = CarWakeWordPolicy.restartDelayMs(error, consecutiveFailures)
            if (delayMs == null) {
                stopEverything()
                return
            }
            if (!isArmed()) hub.setVoiceDucked(false)
            val errNote = if (consecutiveFailures >= 3) VoiceErrors.sentence(error) else null
            publishState(
                phase = if (isArmed()) CarWakePhase.ARMED else CarWakePhase.STANDBY,
                partial = "",
                error = errNote
            )
            scheduleNextListen(delayMs)
        }
    }

    private fun candidatesOf(bundle: Bundle?): List<String> =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    private fun handleWakeCommand(rawRequest: String) {
        val request = rawRequest.trim().take(400)
        if (request.isBlank()) {
            hub.setVoiceDucked(false)
            publishState(CarWakePhase.STANDBY, partial = "")
            scheduleNextListen(180L)
            return
        }
        processingCommand = true
        AppAnalyticsStore(applicationContext).recordIfEnabled(
            metric = AppMetricKey.CAR_WAKE_COMMANDS,
            enabled = AppSettingsStore(applicationContext).shareAnonymousAnalytics
        )
        hub.setVoiceDucked(true)
        _status.value = _status.value.copy(
            active = true,
            phase = CarWakePhase.PROCESSING,
            onDeviceRecognizer = usingOnDeviceRecognizer,
            partialTranscript = "",
            lastCommand = request,
            error = null
        )
        refreshForegroundNotification()

        scope.launch {
            val outcome = try {
                executeCommand(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CommandOutcome(reply = e.message ?: "Couldn't complete that voice request.")
            }

            processingCommand = false
            _events.tryEmit(
                CarWakeAnswerEvent(
                    question = request,
                    reply = outcome.reply,
                    hits = outcome.hits,
                    pinsChanged = outcome.pinsChanged
                )
            )
            _status.value = _status.value.copy(
                lastCommand = request,
                lastReply = outcome.reply,
                partialTranscript = "",
                error = null
            )

            val shouldSpeak = appSettings.speakReplies && speaker.available && outcome.reply.isNotBlank()
            if (shouldSpeak) {
                speakingReply = true
                hub.setVoiceDucked(true)
                publishState(CarWakePhase.PROCESSING, partial = "")
                speaker.setVoicePreset(VoicePreset.fromKey(appSettings.voicePresetKey))
                speaker.say(AssistantAnswer.spoken(outcome.reply), interrupt = true) {
                    speakingReply = false
                    hub.setVoiceDucked(false)
                    if (outcome.stopServiceAfterReply) {
                        stopEverything()
                    } else if (!userPaused && !manualMicPaused) {
                        publishState(CarWakePhase.STANDBY, partial = "")
                        scheduleNextListen(220L)
                    } else {
                        publishState(CarWakePhase.PAUSED, partial = "")
                    }
                }
            } else {
                hub.setVoiceDucked(false)
                if (outcome.stopServiceAfterReply) {
                    stopEverything()
                } else if (!userPaused && !manualMicPaused) {
                    publishState(CarWakePhase.STANDBY, partial = "")
                    scheduleNextListen(200L)
                } else {
                    publishState(CarWakePhase.PAUSED, partial = "")
                }
            }
        }
    }

    private suspend fun executeCommand(said: String): CommandOutcome {
        // 1. Immediate hands-free Car Play transport & quick-pin commands.
        CarWakeWordPolicy.parseControlCommand(said)?.let { control ->
            return executeControlCommand(control)
        }

        // 2. "find music that fits …" mood mix requests.
        AssistantParser.findMusic(said)?.let { find ->
            return executeMoodMix(find.text)
        }

        // 3. "I'm going from <pin> to <pin>" between-pins route requests, falling through to
        //    single-destination requests ("I'm going to …" / "on my way to …").
        val routeRequest = AssistantParser.route(said)
        if (routeRequest != null) {
            val currentPlaylists = withContext(Dispatchers.IO) { playlists.all() }
            val currentPins = withContext(Dispatchers.IO) { pins.all() }
            val currentTrails = withContext(Dispatchers.IO) { trails.all() }
            val leg = SoundTrailLogic.findLegBetweenPlaces(
                fromPlace = routeRequest.from,
                toPlace = routeRequest.to,
                trails = currentTrails,
                pins = currentPins,
                playlists = currentPlaylists
            )
            if (leg != null) {
                appSettings.setWalkSession(leg.trail.id, 0)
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
                return CommandOutcome(
                    reply = "Playing \u201C${leg.playlist.name}\u201D for the ride from $fromLabel to $toLabel.",
                    hits = hits
                )
            }
        }

        (routeRequest?.to ?: AssistantParser.destination(said))?.let { destination ->
            val currentPlaylists = withContext(Dispatchers.IO) { playlists.all() }
            val currentAutomations = withContext(Dispatchers.IO) { automations.all() }
            val currentPins = withContext(Dispatchers.IO) { pins.all() }
            val currentTrails = withContext(Dispatchers.IO) { trails.all() }
            // Voice tie-breaker: pin any matching Sound Trail as the active route so leaving Home
            // automatically prioritizes this destination's between-pins leg playlist.
            SoundTrailLogic.findTrailForDestination(destination, currentTrails, currentPins)?.let { matched ->
                appSettings.setWalkSession(matched.id, 0)
            }
            val match = PlacePlaylistMatcher.match(
                destination = destination,
                playlists = currentPlaylists,
                automations = currentAutomations,
                pins = currentPins,
                trails = currentTrails
            )
            if (match != null) {
                val playable = AssistantAnswer.playable(match.hits)
                if (playable.isNotEmpty()) {
                    hub.play(playable.map { it.toQueueEntry() }, 0)
                }
                return CommandOutcome(
                    reply = PlacePlaylistMatcher.replySentence(destination, match),
                    hits = match.hits
                )
            }
            val locationMood = LocationMoodMapper.forDestination(destination)
            if (locationMood != null) {
                val queries = listOf(locationMood.playlistQuery) + locationMood.fallbackQueries
                val taste = tasteStore.profile()
                var chosen: YouTubeMusicCollection? = null
                var chosenTracks: List<TrackResult> = emptyList()
                for (query in queries) {
                    val playlistsFound = runCatching {
                        TasteAskRanker.rankCommunityPlaylists(
                            youTubeMusic.searchPlaylists(query, YouTubeMusicPlaylistScope.COMMUNITY),
                            taste
                        )
                    }.getOrDefault(emptyList())
                    for (candidate in playlistsFound.take(3)) {
                        val loaded = runCatching {
                            youTubeMusic.playlistTracks(candidate.browseId).mapNotNull { track ->
                                val link = YouTubeMusicRef.link(track.videoId) ?: return@mapNotNull null
                                TrackResult(
                                    title = track.title,
                                    artist = track.artist.ifBlank { "Unknown artist" },
                                    url = link.url,
                                    provider = MusicProvider.YOUTUBE_MUSIC,
                                    durationMs = track.durationMs
                                )
                            }.distinctBy { it.url }
                        }.getOrDefault(emptyList())
                        if (loaded.isNotEmpty()) {
                            chosen = candidate
                            chosenTracks = loaded
                            break
                        }
                    }
                    if (chosen != null) break
                }
                if (chosen != null && chosenTracks.isNotEmpty()) {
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
                    return CommandOutcome(
                        reply = "Heading to ${locationMood.destination} — playing ${locationMood.moodLabel} from \u201C${chosen.title}\u201D (${hits.size} $unit).",
                        hits = hits
                    )
                }
            }
            return CommandOutcome(
                reply = PlacePlaylistMatcher.replySentence(destination, null),
                hits = emptyList()
            )
        }

        // 4. "play a … community playlist" YouTube Music community playlist requests.
        AssistantParser.communityPlaylist(said)?.let { topic ->
            val playlistsFound = TasteAskRanker.rankCommunityPlaylists(
                youTubeMusic.searchPlaylists(topic, YouTubeMusicPlaylistScope.COMMUNITY),
                tasteStore.profile()
            )
            var chosen: YouTubeMusicCollection? = null
            var chosenTracks: List<TrackResult> = emptyList()
            for (candidate in playlistsFound.take(3)) {
                val loaded = runCatching {
                    youTubeMusic.playlistTracks(candidate.browseId).mapNotNull { track ->
                        val link = YouTubeMusicRef.link(track.videoId) ?: return@mapNotNull null
                        TrackResult(
                            title = track.title,
                            artist = track.artist.ifBlank { "Unknown artist" },
                            url = link.url,
                            provider = MusicProvider.YOUTUBE_MUSIC,
                            durationMs = track.durationMs
                        )
                    }.distinctBy { it.url }
                }.getOrDefault(emptyList())
                if (loaded.isNotEmpty()) {
                    chosen = candidate
                    chosenTracks = loaded
                    break
                }
            }
            if (chosen == null || chosenTracks.isEmpty()) {
                return CommandOutcome(reply = "No playable community playlist matched \u201C$topic\u201D.")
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
            val unit = if (hits.size == 1) "song" else "songs"
            return CommandOutcome(
                reply = "Playing community playlist \u201C${chosen.title}\u201D$curator (${hits.size} $unit).",
                hits = hits
            )
        }

        // 5. General song, artist, or mood requests.
        val request = AssistantParser.parse(said)
            ?: return CommandOutcome(reply = "Say the song, destination, or mood you would like to hear.")

        if (request.mood) {
            return executeMoodMix(request.query)
        }

        val currentPins = withContext(Dispatchers.IO) { pins.all() }
        val currentPlaylists = withContext(Dispatchers.IO) { playlists.all() }
        val mine = AssistantLibrary.search(request, currentPins, currentPlaylists)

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
        val hits = TasteAskRanker.rankHits(AssistantAnswer.merge(mine, found), tasteStore.profile())
        val playable = AssistantAnswer.playable(hits)
        if (playable.isNotEmpty()) {
            hub.play(playable.map { it.toQueueEntry() }, 0)
        }
        val spokenError = failure.takeIf { hits.isEmpty() }
        return CommandOutcome(
            reply = AssistantAnswer.sentence(hits, searched = searched, error = spokenError),
            hits = hits
        )
    }

    private suspend fun executeControlCommand(command: CarVoiceCommand): CommandOutcome = when (command) {
        CarVoiceCommand.Pause -> {
            hub.pause()
            CommandOutcome(reply = "Paused.")
        }
        CarVoiceCommand.Resume -> {
            hub.play()
            CommandOutcome(reply = "Resuming playback.")
        }
        CarVoiceCommand.Stop -> {
            hub.stopPlayback()
            CommandOutcome(reply = "Stopped playback.")
        }
        CarVoiceCommand.Next -> {
            if (hub.canSkipNext() || hub.currentEntry() == null) {
                hub.skipToNext()
                CommandOutcome(reply = "Next song.")
            } else {
                CommandOutcome(reply = "Already at the end of the queue.")
            }
        }
        CarVoiceCommand.Previous -> {
            hub.skipToPrevious()
            CommandOutcome(reply = "Previous song.")
        }
        is CarVoiceCommand.SetShuffle -> {
            val enabled = if (command.enabled == null) hub.toggleShuffle() else hub.setShuffle(command.enabled)
            CommandOutcome(reply = if (enabled) "Shuffle on." else "Shuffle off.")
        }
        is CarVoiceCommand.SetRepeat -> {
            val mode = hub.setRepeatMode(command.mode)
            val label = when (mode) {
                RepeatMode.OFF -> "Repeat off."
                RepeatMode.ALL -> "Repeating the queue."
                RepeatMode.ONE -> "Repeating this song."
            }
            CommandOutcome(reply = label)
        }
        CarVoiceCommand.WhatsPlaying -> {
            val now = hub.player.state.value
            val entry = hub.currentEntry()
            val title = now?.title?.takeIf { it.isNotBlank() } ?: entry?.title
            val artist = (now?.artist?.takeIf { it.isNotBlank() } ?: entry?.artist).orEmpty()
            if (title.isNullOrBlank()) {
                CommandOutcome(reply = "Nothing is playing right now.")
            } else {
                val by = if (artist.isNotBlank()) " by $artist" else ""
                CommandOutcome(reply = "Now playing $title$by.")
            }
        }
        CarVoiceCommand.PinCurrentSong -> pinCurrentSongHandsFree()
        CarVoiceCommand.StopListening -> CommandOutcome(
            reply = "Turning off Car Play wake word.",
            stopServiceAfterReply = true
        )
    }

    private suspend fun pinCurrentSongHandsFree(): CommandOutcome {
        val now = hub.player.state.value
        val entry = hub.currentEntry()
        val title = (now?.title?.takeIf { it.isNotBlank() } ?: entry?.title).orEmpty().trim()
        val artist = (now?.artist?.takeIf { it.isNotBlank() } ?: entry?.artist).orEmpty().trim()
        val url = (entry?.url ?: now?.coverUrl).orEmpty().trim()
        val link = MusicLinkParser.fromText(url)
        if (title.isBlank() || link == null) {
            return CommandOutcome(
                reply = "Play a YouTube Music or Jellyfin song first to pin it here."
            )
        }
        if (!locationReader.hasPermission()) {
            return CommandOutcome(
                reply = "Allow location access in Soundtrail first so pins know where you are."
            )
        }
        val point = try {
            locationReader.locate()
        } catch (e: Exception) {
            return CommandOutcome(reply = e.message ?: "Couldn't read your GPS location right now.")
        }
        val newPin = MusicPin(
            id = UUID.randomUUID().toString(),
            title = title.take(120),
            artist = artist.take(120),
            place = "Somewhere special",
            note = "Pinned hands-free in Car Play",
            url = link.url,
            provider = link.provider,
            point = point,
            createdAt = System.currentTimeMillis()
        )
        withContext(Dispatchers.IO) {
            val updated = (pins.all() + newPin).sortedByDescending { it.createdAt }
            pins.replaceAll(updated)
        }
        hub.notifyLibraryChanged()
        return CommandOutcome(
            reply = "Pinned $title to your current location.",
            pinsChanged = true
        )
    }

    private suspend fun executeMoodMix(moodText: String): CommandOutcome {
        val profile = MoodEngine.analyze(moodText, MoodContext())
        val currentPins = withContext(Dispatchers.IO) { pins.all() }
        val currentPlaylists = withContext(Dispatchers.IO) { playlists.all() }
        val seen = HashSet<String>()
        val candidates = mutableListOf<MoodCandidate>()
        fun addCandidate(id: String, title: String, artist: String, url: String?, origin: String, createdAt: Long) {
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
        currentPins.forEach { addCandidate(it.id, it.title, it.artist, it.url, "Pin", it.createdAt) }
        currentPlaylists.forEach { pl ->
            pl.items.forEach { item ->
                addCandidate(item.id, item.title, item.artist, item.url, pl.name, item.createdAt)
            }
        }
        val ranked = MoodMixer.build(profile, candidates, limit = 16, taste = tasteStore.profile())
        val playableEntries = ranked.mapNotNull { track ->
            val url = track.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            QueueEntry(
                mediaId = LibraryMedia.song(track.key),
                title = track.title,
                artist = track.artist,
                detail = "${profile.label} mix \u00b7 ${track.origin}",
                provider = track.provider,
                url = url
            )
        }
        if (playableEntries.isNotEmpty()) {
            hub.play(playableEntries, 0)
            val hits = ranked.take(AssistantAnswer.MAX_HITS).map { track ->
                AssistantHit(
                    title = track.title,
                    artist = track.artist,
                    provider = track.provider,
                    detail = "${profile.label} mix \u00b7 ${track.origin}",
                    itemId = track.key,
                    url = track.url
                )
            }
            val unit = if (playableEntries.size == 1) "song" else "songs"
            return CommandOutcome(
                reply = "Playing a ${profile.label.lowercase(Locale.ROOT)} mix (${playableEntries.size} $unit).",
                hits = hits
            )
        }

        // Empty local library fallback: search YouTube Music for the mood's search terms.
        val searchQuery = profile.query.ifBlank { moodText }
        val ytTracks = runCatching { youTubeMusic.searchTracks(searchQuery) }.getOrDefault(emptyList())
        if (ytTracks.isNotEmpty()) {
            val hits = ytTracks.take(AssistantAnswer.MAX_HITS).map { track ->
                AssistantHit(
                    title = track.title,
                    artist = track.artist,
                    provider = track.provider,
                    detail = "${profile.label} mix \u00b7 ${track.provider.label}",
                    url = track.url
                )
            }
            hub.play(hits.map { it.toQueueEntry() }, 0)
            return CommandOutcome(
                reply = "Playing a ${profile.label.lowercase(Locale.ROOT)} mix from YouTube Music (${hits.size} songs).",
                hits = hits
            )
        }
        return CommandOutcome(reply = "No playable songs matched that ${profile.label.lowercase(Locale.ROOT)} mood yet.")
    }

    private fun publishState(
        phase: CarWakePhase,
        partial: String = _status.value.partialTranscript,
        error: String? = _status.value.error
    ) {
        _status.value = _status.value.copy(
            active = true,
            phase = phase,
            onDeviceRecognizer = usingOnDeviceRecognizer,
            partialTranscript = partial,
            error = error
        )
        refreshForegroundNotification()
    }

    private fun refreshForegroundNotification() {
        // Car Play wake word runs silently without an ongoing notification.
    }

    private fun buildNotification(current: CarWakeStatus): Notification {
        val title = when (current.phase) {
            CarWakePhase.ARMED -> "Heard \u201CSound Trail\u201D \u2014 listening\u2026"
            CarWakePhase.PROCESSING -> "Car Play \u00b7 ${current.lastCommand.ifBlank { "Working\u2026" }}"
            CarWakePhase.PAUSED -> "Car Play wake word paused"
            else -> "Car Play active \u00b7 Say \u201CSound Trail\u201D"
        }
        val recognizerBadge = if (current.onDeviceRecognizer) "On-device voice \u00b7 " else ""
        val text = when {
            current.phase == CarWakePhase.ARMED && current.partialTranscript.isNotBlank() ->
                current.partialTranscript
            !current.lastReply.isNullOrBlank() && current.phase == CarWakePhase.STANDBY ->
                current.lastReply
            current.phase == CarWakePhase.PAUSED ->
                "Tap Resume to listen for \u201CSound Trail\u201D or \u201CSoundTrail\u201D again."
            else ->
                "${recognizerBadge}Say \u201CSound Trail\u201D or \u201CSoundTrail\u201D anytime to request music."
        }

        val openApp = PendingIntent.getActivity(
            this,
            50,
            Intent(this, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseOrResumeAction = if (current.phase == CarWakePhase.PAUSED) {
            NotificationCompat.Action.Builder(
                R.drawable.ic_media_play,
                "Resume",
                serviceActionIntent(ACTION_RESUME, 52)
            ).build()
        } else {
            NotificationCompat.Action.Builder(
                R.drawable.ic_media_pause,
                "Pause",
                serviceActionIntent(ACTION_PAUSE, 53)
            ).build()
        }
        val stopAction = NotificationCompat.Action.Builder(
            R.drawable.ic_media_stop,
            "Turn off",
            serviceActionIntent(ACTION_STOP, 54)
        ).build()

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_soundtrail_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(pauseOrResumeAction)
            .addAction(stopAction)
            .build()
            .apply {
                flags = flags or android.app.Notification.FLAG_NO_CLEAR or android.app.Notification.FLAG_ONGOING_EVENT
            }
    }

    private fun serviceActionIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, CarWakeWordService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun stopEverything() {
        main.removeCallbacksAndMessages(null)
        generation++
        listening = false
        armedUntilMs = 0L
        if (::hub.isInitialized) hub.setVoiceDucked(false)
        destroyRecognizer()
        _status.value = CarWakeStatus()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }
}
