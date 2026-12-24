package mob5824.soundtrail.app.automation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import mob5824.soundtrail.app.MainActivity
import mob5824.soundtrail.app.R
import mob5824.soundtrail.app.data.AppSettingsStore
import mob5824.soundtrail.app.data.GeoPoint
import mob5824.soundtrail.app.data.PinStore
import mob5824.soundtrail.app.data.PlaylistStore
import mob5824.soundtrail.app.data.SoundTrailLogic
import mob5824.soundtrail.app.data.TrailForkState
import mob5824.soundtrail.app.data.TrailLegTrigger
import mob5824.soundtrail.app.data.TrailStore
import mob5824.soundtrail.app.playback.PlaybackHub
import mob5824.soundtrail.app.playback.toQueueEntry
import java.time.LocalDate
import java.time.LocalTime

/**
 * Opt-in foreground service that watches location, motion, and time for pin arrival prompts,
 * pre-approved place auto-play, and custom automation triggers. Android requires the persistent
 * notification shown here, which keeps the watch visible at all times. Coordinates never leave
 * the device.
 */
class LocationWatchService : Service() {
    companion object {
        data class WalkAdvanceEvent(
            val trailId: String,
            val stopIndex: Int,
            val stopTitle: String,
            val totalStops: Int
        )

        const val ACTION_START = "app.soundtrail.watch.START"
        const val ACTION_STOP = "app.soundtrail.watch.STOP"
        const val ACTION_PLAY_ARRIVAL = "app.soundtrail.watch.PLAY_ARRIVAL"
        const val ACTION_ALWAYS_PLAY_ARRIVAL = "app.soundtrail.watch.ALWAYS_PLAY_ARRIVAL"
        const val ACTION_ASK_NEXT_TIME_ARRIVAL = "app.soundtrail.watch.ASK_NEXT_TIME_ARRIVAL"
        const val ACTION_DISMISS_ARRIVAL = "app.soundtrail.watch.DISMISS_ARRIVAL"
        const val ACTION_SELECT_TRAIL_LEG = "app.soundtrail.watch.SELECT_TRAIL_LEG"

        const val EXTRA_OPEN_LISTS = "open_lists"
        const val EXTRA_PLAY_PLAYLIST = "play_playlist"
        const val EXTRA_ARRIVAL_PROMPT_PIN_ID = "arrival_prompt_pin_id"
        private const val EXTRA_ARRIVAL_PIN_ID = "arrival_pin_id"
        private const val EXTRA_ARRIVAL_CLUSTER_IDS = "arrival_cluster_ids"
        private const val EXTRA_ARRIVAL_NOTIFICATION_ID = "arrival_notification_id"
        private const val EXTRA_FORK_TRAIL_ID = "fork_trail_id"
        private const val EXTRA_FORK_PLAYLIST_ID = "fork_playlist_id"

        private const val CHANNEL_ID = "soundtrail_automation"
        private const val ARRIVAL_PROMPT_CHANNEL_ID = "soundtrail_pin_arrival"
        private const val ARRIVAL_AUTO_CHANNEL_ID = "soundtrail_pin_autoplay"
        private const val WATCH_NOTIFICATION_ID = 41
        private const val FORK_NOTIFICATION_ID = 42
        private const val FORK_EXPIRY_MS = 20 * 60_000L
        private const val TICK_MS = 60_000L
        private const val LOCATION_INTERVAL_MS = 20_000L
        private const val LOCATION_DISTANCE_M = 25f

        private val _status = MutableStateFlow(WatchStatus())
        val status = _status.asStateFlow()

        /** Emits whenever a notification action changes a pin's pre-approved auto-play flag. */
        private val _pinApprovalChanges = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val pinApprovalChanges = _pinApprovalChanges.asSharedFlow()

        /** Emits whenever background GPS advances an active Sound Trail Walk Mode stop. */
        private val _walkAdvances = MutableSharedFlow<WalkAdvanceEvent>(extraBufferCapacity = 4)
        val walkAdvances = _walkAdvances.asSharedFlow()

        fun start(context: Context) {
            runCatching {
                context.startService(
                    Intent(context, LocationWatchService::class.java).setAction(ACTION_START)
                )
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LocationWatchService::class.java))
            _status.value = WatchStatus()
        }

        internal fun ensureChannels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Playlist automations",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "Triggers playlists from places, motion, and time" }
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    ARRIVAL_PROMPT_CHANNEL_ID,
                    "Place arrival prompts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Asks if you want to play a place's playlist when you arrive at a pin"
                }
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    ARRIVAL_AUTO_CHANNEL_ID,
                    "Pre-approved place playback",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Alerts when a pre-approved pin starts playing automatically on arrival"
                }
            )
        }

        internal fun arrivalNotificationId(pinId: String): Int =
            4_000 + (pinId.hashCode() and 0x7FFF)

        internal fun cancelArrivalNotification(context: Context, pinId: String) {
            runCatching {
                context.getSystemService(NotificationManager::class.java)
                    ?.cancel(arrivalNotificationId(pinId))
            }
        }

        /**
         * Posts either the high-priority arrival question notification ("Want to play…?") or the
         * confirmation notification for a pre-approved auto-playing pin.
         */
        internal fun postArrivalNotification(context: Context, decision: PinArrivalDecision) {
            ensureChannels(context)
            val appCtx = context.applicationContext
            val notifId = arrivalNotificationId(decision.pin.id)
            val clusterIds = decision.clusterPinIds.toTypedArray()

            fun actionServiceIntent(action: String, reqOffset: Int): PendingIntent {
                val intent = Intent(appCtx, LocationWatchService::class.java)
                    .setAction(action)
                    .putExtra(EXTRA_ARRIVAL_PIN_ID, decision.pin.id)
                    .putExtra(EXTRA_ARRIVAL_CLUSTER_IDS, clusterIds)
                    .putExtra(EXTRA_ARRIVAL_NOTIFICATION_ID, notifId)
                return PendingIntent.getService(
                    appCtx,
                    notifId * 8 + reqOffset,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

            val channel = if (decision.autoPlay) ARRIVAL_AUTO_CHANNEL_ID else ARRIVAL_PROMPT_CHANNEL_ID
            val contentIntent = PendingIntent.getActivity(
                appCtx,
                notifId * 8 + 1,
                Intent(appCtx, MainActivity::class.java).apply {
                    if (!decision.autoPlay) {
                        putExtra(EXTRA_ARRIVAL_PROMPT_PIN_ID, decision.pin.id)
                    }
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(appCtx, channel)
                .setSmallIcon(R.drawable.ic_soundtrail_notification)
                .setContentTitle(decision.notificationTitle)
                .setContentText(decision.notificationBody)
                .setStyle(NotificationCompat.BigTextStyle().bigText(decision.notificationBody))
                .setContentIntent(contentIntent)
                .setAutoCancel(true)

            if (decision.autoPlay) {
                builder
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .addAction(0, "Ask next time", actionServiceIntent(ACTION_ASK_NEXT_TIME_ARRIVAL, 4))
            } else {
                builder
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                    .addAction(0, "Yes, play", actionServiceIntent(ACTION_PLAY_ARRIVAL, 2))
                    .addAction(0, "Always play", actionServiceIntent(ACTION_ALWAYS_PLAY_ARRIVAL, 3))
                    .addAction(0, "Not now", actionServiceIntent(ACTION_DISMISS_ARRIVAL, 5))
            }

            runCatching {
                appCtx.getSystemService(NotificationManager::class.java)
                    ?.notify(notifId, builder.build())
            }
        }
    }

    private lateinit var rules: AutomationStore
    private lateinit var pins: PinStore
    private lateinit var playlists: PlaylistStore
    private lateinit var trails: TrailStore
    private lateinit var appSettings: AppSettingsStore
    private lateinit var arrivalState: PinArrivalStateStore
    private val handler = Handler(Looper.getMainLooper())
    private var lastFix: Location? = null
    private var previousEvalPoint: GeoPoint? = null
    private var activeFork: TrailForkState? = null

    private val tick = object : Runnable {
        override fun run() {
            evaluate()
            handler.postDelayed(this, TICK_MS)
        }
    }

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            lastFix = location
            evaluate()
        }

        // Explicitly implemented: older OS levels declare these abstract.
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        rules = AutomationStore(this)
        pins = PinStore(this)
        playlists = PlaylistStore(this)
        trails = TrailStore(this)
        appSettings = AppSettingsStore(this)
        arrivalState = PinArrivalStateStore(this)
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PLAY_ARRIVAL,
            ACTION_ALWAYS_PLAY_ARRIVAL,
            ACTION_ASK_NEXT_TIME_ARRIVAL,
            ACTION_DISMISS_ARRIVAL -> {
                handleArrivalAction(intent)
                if (!_status.value.running) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                return START_STICKY
            }
            ACTION_SELECT_TRAIL_LEG -> {
                handleSelectTrailLeg(intent)
                if (!_status.value.running) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                return START_STICKY
            }
        }
        startInForeground()
        registerUpdates()
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        unregisterUpdates()
        _status.value = WatchStatus()
        super.onDestroy()
    }

    private fun handleArrivalAction(intent: Intent) {
        val action = intent.action ?: return
        val notifId = intent.getIntExtra(EXTRA_ARRIVAL_NOTIFICATION_ID, -1)
        if (notifId >= 0) {
            runCatching { getSystemService(NotificationManager::class.java)?.cancel(notifId) }
        }
        if (action == ACTION_DISMISS_ARRIVAL) return

        val pinId = intent.getStringExtra(EXTRA_ARRIVAL_PIN_ID).orEmpty()
        val clusterIds = intent.getStringArrayExtra(EXTRA_ARRIVAL_CLUSTER_IDS)?.toSet().orEmpty() +
            listOfNotNull(pinId.takeIf { it.isNotBlank() })

        if (action == ACTION_ALWAYS_PLAY_ARRIVAL || action == ACTION_ASK_NEXT_TIME_ARRIVAL) {
            val approve = action == ACTION_ALWAYS_PLAY_ARRIVAL
            val existing = pins.all()
            if (existing.any { it.id in clusterIds && it.autoPlayOnArrival != approve }) {
                val updated = existing.map { candidate ->
                    if (candidate.id in clusterIds) candidate.copy(autoPlayOnArrival = approve)
                    else candidate
                }
                pins.replaceAll(updated)
                _pinApprovalChanges.tryEmit(pinId)
            }
            if (!approve) return
        }

        // Play the place's resolved playlist directly through the shared PlaybackHub.
        val allPins = pins.all()
        val targetPin = allPins.firstOrNull { it.id == pinId } ?: return
        val resolved = PinArrivalPolicy.resolveForPin(
            pin = targetPin,
            pins = allPins,
            playlists = playlists.all(),
            automations = rules.all(),
            trails = trails.all()
        ) ?: return
        PlaybackHub.shared(this).play(resolved.entries, 0)
    }

    private fun handleSelectTrailLeg(intent: Intent) {
        runCatching { getSystemService(NotificationManager::class.java)?.cancel(FORK_NOTIFICATION_ID) }
        val trailId = intent.getStringExtra(EXTRA_FORK_TRAIL_ID).orEmpty()
        val playlistId = intent.getStringExtra(EXTRA_FORK_PLAYLIST_ID).orEmpty()
        activeFork = null
        if (trailId.isNotBlank()) {
            appSettings.setWalkSession(trailId, 0)
        }
        val playlist = playlists.all().firstOrNull { it.id == playlistId } ?: return
        val entries = playlist.items.map { it.toQueueEntry(playlist.name) }.filter { it.hasSource }
        if (entries.isNotEmpty()) {
            PlaybackHub.shared(this).playWithFade(entries, 0)
        }
    }

    private fun postTrailForkNotification(candidates: List<TrailLegTrigger>) {
        ensureChannels(this)
        val fromName = candidates.firstOrNull()?.fromPin?.place?.takeIf { it.isNotBlank() }
            ?: candidates.firstOrNull()?.fromPin?.title
            ?: "your last pin"
        val builder = NotificationCompat.Builder(this, ARRIVAL_PROMPT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_soundtrail_notification)
            .setContentTitle("Where are you headed?")
            .setContentText("Multiple Sound Trails leave $fromName — pick your route or keep moving.")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openListsIntent())

        candidates.take(3).forEachIndexed { idx, candidate ->
            val label = candidate.toPin.place.takeIf {
                it.isNotBlank() && !it.equals("Somewhere special", ignoreCase = true)
            } ?: candidate.trail.name
            val pickIntent = Intent(this, LocationWatchService::class.java)
                .setAction(ACTION_SELECT_TRAIL_LEG)
                .putExtra(EXTRA_FORK_TRAIL_ID, candidate.trail.id)
                .putExtra(EXTRA_FORK_PLAYLIST_ID, candidate.playlist.id)
            val pending = PendingIntent.getService(
                this,
                FORK_NOTIFICATION_ID * 8 + idx,
                pickIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, label.take(24), pending)
        }
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(FORK_NOTIFICATION_ID, builder.build())
        }
    }

    private fun buildWatchNotification(subtitle: String) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_soundtrail_notification)
            .setContentTitle("Soundtrail is watching")
            .setContentText(subtitle)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(openListsIntent())
            .build()
            .apply {
                flags = flags or android.app.Notification.FLAG_NO_CLEAR or android.app.Notification.FLAG_ONGOING_EVENT
            }

    private fun startInForeground() {
        // Run silently in the background (with Unrestricted battery usage) without a persistent
        // watching notification; notifications are posted only when asking whether to play.
        runCatching {
            getSystemService(NotificationManager::class.java)?.cancel(WATCH_NOTIFICATION_ID)
        }
    }

    private fun registerUpdates() {
        val manager = getSystemService(LocationManager::class.java)
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { provider ->
            runCatching {
                if (manager.isProviderEnabled(provider)) {
                    manager.requestLocationUpdates(
                        provider, LOCATION_INTERVAL_MS, LOCATION_DISTANCE_M, listener, Looper.getMainLooper()
                    )
                }
            }
        }
        // Seed with the freshest known fix so triggers can fire before the next update.
        runCatching {
            lastFix = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                ?: lastFix
        }
    }

    private fun unregisterUpdates() {
        runCatching { getSystemService(LocationManager::class.java).removeUpdates(listener) }
    }

    private fun evaluate() {
        val now = System.currentTimeMillis()
        val minuteOfDay = LocalTime.now().get(java.time.temporal.ChronoField.MINUTE_OF_DAY)
        val fix = lastFix
        val motion = MotionClassifier.classify(fix?.speed ?: Float.NaN)
        val point = fix?.let { GeoPoint(it.latitude, it.longitude) }?.takeIf(GeoPoint::isValid)
        _status.value = WatchStatus(
            running = true,
            motion = motion,
            location = point,
            minuteOfDay = minuteOfDay,
            updatedAt = now
        )

        val allRules = rules.all()
        val allPlaylists = playlists.all()
        val home = appSettings.homePlace
        val timeOnlyAtHome = appSettings.timeRulesOnlyAtHome
        val activeWalkTrailId = appSettings.walkModeTrailId

        if (point != null && activeWalkTrailId != null) {
            evaluateWalkMode(activeWalkTrailId, point)
        } else if (point != null && appSettings.pinArrivalAlerts) {
            evaluatePinArrivals(point, now, allRules, allPlaylists)
        }

        val triggerContext = TriggerContext(
            motion = motion,
            location = point,
            minuteOfDay = minuteOfDay,
            home = home,
            timeRulesOnlyAtHome = timeOnlyAtHome,
            dayOfWeek = LocalDate.now().dayOfWeek.value
        )
        val due = AutomationEngine.due(allRules, triggerContext, now, rules::lastFiredAt)
        val rule = due.firstOrNull() ?: return
        val playlist = allPlaylists.firstOrNull { it.id == rule.playlistId } ?: return
        val hub = PlaybackHub.shared(this)
        val playableEntries = playlist.items.map { it.toQueueEntry(playlist.name) }.filter { it.hasSource }
        val nowPlaying = hub.player.state.value
        val activeIds = if (nowPlaying != null && (nowPlaying.playing || nowPlaying.buffering)) {
            hub.queueState.value.entries.mapTo(HashSet()) { it.mediaId }
        } else {
            emptySet()
        }
        val alreadyPlayingPlaylist = activeIds.isNotEmpty() && playableEntries.any { it.mediaId in activeIds }
        rules.markFired(rule.id, now)
        if (alreadyPlayingPlaylist) return
        if (rule.autoPlay && playableEntries.isNotEmpty()) {
            hub.playWithFade(playableEntries, 0)
        } else {
            notifyTrigger(rule, playlist.name, home, timeOnlyAtHome)
        }
    }

    private fun evaluatePinArrivals(
        point: GeoPoint,
        now: Long,
        allRules: List<AutomationRule>,
        allPlaylists: List<mob5824.soundtrail.app.data.Playlist>
    ) {
        val hub = PlaybackHub.shared(this)
        val nowPlaying = hub.player.state.value
        val activeIds = if (nowPlaying != null && (nowPlaying.playing || nowPlaying.buffering)) {
            hub.queueState.value.entries.mapTo(HashSet()) { it.mediaId }
        } else {
            emptySet()
        }

        val previousInside = arrivalState.insidePinIds()
        val allPins = pins.all()
        val allTrails = trails.all()
        val outcome = PinArrivalPolicy.evaluate(
            location = point,
            pins = allPins,
            playlists = allPlaylists,
            automations = allRules,
            trails = allTrails,
            previousInsidePinIds = previousInside,
            nowMs = now,
            lastFiredAt = arrivalState::lastFiredAt,
            activePlayingMediaIds = activeIds
        )
        arrivalState.saveInsidePinIds(outcome.insidePinIds)
        val decision = outcome.decision
        if (decision != null) {
            activeFork = null
            runCatching { getSystemService(NotificationManager::class.java)?.cancel(FORK_NOTIFICATION_ID) }
            arrivalState.markFired(decision.clusterPinIds, now)
            if (decision.autoPlay) {
                hub.playWithFade(decision.entries, 0)
            } else {
                postArrivalNotification(this, decision)
            }
            previousEvalPoint = point
            return
        }

        // If the listener just left a pin that starts one or more trail legs:
        // - Single trail (or preferred trail already chosen via Walk Mode / Ask): play immediately.
        // - Multiple trails leaving the same pin (e.g. Home -> Gym & Home -> Church): start a
        //   pending fork tracker that watches heading & progress past the fork AND posts a quick
        //   "Where are you headed?" chooser notification.
        val departingCandidates = SoundTrailLogic.detectLegDepartureCandidates(
            previousInsidePinIds = previousInside,
            currentInsidePinIds = outcome.insidePinIds,
            trails = allTrails,
            pins = allPins,
            playlists = allPlaylists,
            preferredTrailId = appSettings.walkModeTrailId
        )
        when {
            departingCandidates.size == 1 -> {
                activeFork = null
                val chosen = departingCandidates.first()
                val alreadyPlayingLeg = activeIds.isNotEmpty() &&
                    chosen.entries.any { it.mediaId in activeIds }
                if (!alreadyPlayingLeg) {
                    hub.playWithFade(chosen.entries, 0)
                }
            }
            departingCandidates.size >= 2 -> {
                activeFork = TrailForkState(
                    originPoint = point,
                    startedAtMs = now,
                    candidates = departingCandidates
                )
                postTrailForkNotification(departingCandidates)
            }
            else -> {
                val fork = activeFork
                if (fork != null) {
                    if (now - fork.startedAtMs > FORK_EXPIRY_MS) {
                        activeFork = null
                        runCatching {
                            getSystemService(NotificationManager::class.java)?.cancel(FORK_NOTIFICATION_ID)
                        }
                    } else {
                        val winner = SoundTrailLogic.resolveForkOnMove(
                            fork = fork,
                            previousPoint = previousEvalPoint,
                            currentPoint = point
                        )
                        if (winner != null && winner.trail.id != fork.activeTrailId) {
                            activeFork = fork.copy(activeTrailId = winner.trail.id)
                            runCatching {
                                getSystemService(NotificationManager::class.java)?.cancel(FORK_NOTIFICATION_ID)
                            }
                            val alreadyPlayingLeg = activeIds.isNotEmpty() &&
                                winner.entries.any { it.mediaId in activeIds }
                            if (!alreadyPlayingLeg) {
                                hub.playWithFade(winner.entries, 0)
                            }
                        }
                    }
                }
            }
        }
        previousEvalPoint = point
    }

    private fun evaluateWalkMode(trailId: String, point: GeoPoint) {
        val trail = trails.all().firstOrNull { it.id == trailId }
        if (trail == null) {
            appSettings.setWalkSession(null, -1)
            return
        }
        val stops = SoundTrailLogic.orderedPins(trail, pins.all())
        if (stops.isEmpty()) {
            appSettings.setWalkSession(null, -1)
            return
        }
        val currentIdx = appSettings.walkModeStopIndex
        val nextIdx = SoundTrailLogic.nextStopForLocation(stops, point, currentIdx)
        val effectiveIdx = if (nextIdx != null) {
            appSettings.setWalkSession(trail.id, nextIdx)
            PlaybackHub.shared(this).playPins(stops, nextIdx)
            val stop = stops[nextIdx]
            _walkAdvances.tryEmit(
                WalkAdvanceEvent(
                    trailId = trail.id,
                    stopIndex = nextIdx,
                    stopTitle = stop.title,
                    totalStops = stops.size
                )
            )
            nextIdx
        } else {
            currentIdx
        }
    }

    private fun describe(rule: AutomationRule, home: HomePlace?, timeOnlyAtHome: Boolean): String {
        val parts = buildList {
            if (rule.daysOfWeek.isNotEmpty() && rule.daysOfWeek.size < 7) {
                add(AutomationRule.formatDays(rule.daysOfWeek))
            }
            if (rule.fromMinute != null && rule.toMinute != null) {
                add("${AutomationRule.formatTime12h(rule.fromMinute)}–${AutomationRule.formatTime12h(rule.toMinute)}")
            }
            if (rule.requiresHome(timeOnlyAtHome)) {
                val homeLabel = home?.label?.takeIf { it.isNotBlank() } ?: HomePlace.DEFAULT_LABEL
                add("at $homeLabel")
            }
            rule.place?.let { add("at your saved spot") }
            rule.activity?.let { add(it.label.lowercase()) }
            if (rule.autoPlay) add("auto-playing")
        }
        return parts.joinToString(" · ").ifBlank { "trigger matched" }
    }

    private fun notifyTrigger(
        rule: AutomationRule,
        playlistName: String,
        home: HomePlace?,
        timeOnlyAtHome: Boolean
    ) {
        val playIntent = PendingIntent.getActivity(
            this, rule.playlistId.hashCode(),
            Intent(this, MainActivity::class.java)
                .putExtra(EXTRA_PLAY_PLAYLIST, rule.playlistId)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_soundtrail_notification)
            .setContentTitle(rule.name)
            .setContentText("▶ $playlistName — ${describe(rule, home, timeOnlyAtHome)}")
            .setContentIntent(playIntent)
            .addAction(0, "Play playlist", playIntent)
            .addAction(0, "Open Soundtrail", openListsIntent())
            .setAutoCancel(true)
            .build()
        runCatching {
            getSystemService(NotificationManager::class.java).notify(rule.id.hashCode(), notification)
        }
    }

    private fun openListsIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java)
            .putExtra(EXTRA_OPEN_LISTS, true)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
