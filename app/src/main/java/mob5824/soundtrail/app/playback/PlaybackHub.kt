package mob5824.soundtrail.app.playback

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import mob5824.soundtrail.app.automation.AutomationStore
import mob5824.soundtrail.app.auto.AutoTree
import mob5824.soundtrail.app.data.FileStore
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.data.PinStore
import mob5824.soundtrail.app.data.PlayHistoryStore
import mob5824.soundtrail.app.data.PlaylistItem
import mob5824.soundtrail.app.data.PlaylistStore
import mob5824.soundtrail.app.integrations.CoverArtLoader
import mob5824.soundtrail.app.integrations.CoverArtPolicy
import mob5824.soundtrail.app.integrations.JellyfinRef
import mob5824.soundtrail.app.integrations.JellyfinService
import mob5824.soundtrail.app.integrations.MusicLink
import mob5824.soundtrail.app.integrations.MusicLinkParser
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.integrations.YouTubeMusicRef
import mob5824.soundtrail.app.integrations.YouTubeMusicService
import mob5824.soundtrail.app.scrobble.ScrobbleManager
import mob5824.soundtrail.app.scrobble.ScrobbleTrack
import mob5824.soundtrail.app.sync.CloudSyncService
import mob5824.soundtrail.app.voice.CarWakeWordPolicy
import mob5824.soundtrail.app.widget.SoundtrailWidgetProvider

/**
 * The one place playback is decided, for every surface the app has.
 *
 * The in-app bar, the notification, the lockscreen, headset buttons and Android Auto all end
 * up here, and all of them drive the same [JellyfinPlayer] — there is never a second stream,
 * and never a second answer to "what is playing".
 *
 * A *queue* is what makes that possible. Tapping a playlist song in the app queues the
 * playlist, the car's browse tree queues what it just listed, and a mood mix is simply a
 * queue built from the mix. When a song ends the next entry starts, an entry that cannot
 * play reports why and the queue moves on instead of going quiet, and [NowPlayingSession]
 * mirrors all of it to whatever controller is listening.
 *
 * Must be shared() from the main thread: the media session installs a handler when it is built.
 */
internal class PlaybackHub private constructor(context: Context) : SessionTransport {
    companion object {
        /** Past this, "previous" restarts the song instead of stepping back a track. */
        private const val PREVIOUS_RESTARTS_AFTER_MS = 3_000L

        @Volatile
        private var instance: PlaybackHub? = null

        /** The app's single hub; the UI, [PlaybackService] and the car service all use this one. */
        fun shared(context: Context): PlaybackHub = instance ?: synchronized(this) {
            instance ?: PlaybackHub(context.applicationContext).also { instance = it }
        }
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val queue = PlaybackQueue()
    private val files = FileStore(appContext)
    private val pins = PinStore(appContext)
    private val playlists = PlaylistStore(appContext)
    private val jellyfin = JellyfinService(appContext)
    private val youTubeMusic = YouTubeMusicService(appContext)
    private val coverArt = CoverArtLoader.shared(appContext)
    private val cloudSync = CloudSyncService(appContext, pins, playlists, AutomationStore(appContext), files)

    /** The app's single player, kept public so screens can render it directly. */
    val player: JellyfinPlayer = JellyfinPlayer.shared(appContext)

    /** The platform's view of playback: one session for the notification, lockscreen and car. */
    val session = NowPlayingSession(appContext, this)

    private val _queueState = MutableStateFlow(QueueState())
    val queueState: StateFlow<QueueState> = _queueState.asStateFlow()

    /** Things the listener should be told about (a song that will not play, and why). */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** Incremented by every new start, so a slow lookup cannot hand back a song already replaced. */
    private var startToken = 0

    /** The entry whose end has already been acted on, so one completion advances once. */
    private var advancedPast: String? = null

    /** Told when the library changes, so an open car list can refresh. */
    private var libraryWatcher: (() -> Unit)? = null

    private val scrobbles = ScrobbleManager.get(appContext)
    private var scrobbleKey: String? = null
    private var scrobbleTickAtMs: Long = 0L

    private val playHistory = PlayHistoryStore(appContext)
    private var lastRecordedPlayKey: String? = null
    private var lastWidgetSignature: String? = null

    private val _sleepTimer = MutableStateFlow(SleepTimerState())
    val sleepTimer: StateFlow<SleepTimerState> = _sleepTimer.asStateFlow()
    private var sleepTimerJob: Job? = null

    private val _currentArtwork = MutableStateFlow<Bitmap?>(null)
    val currentArtwork: StateFlow<Bitmap?> = _currentArtwork.asStateFlow()
    private var artworkJob: Job? = null
    private var loadedArtworkKey: String? = null

    init {
        scrobbles.flush()
        scope.launch {
            coverArt.enabled.collect {
                syncArtwork(player.state.value)
            }
        }
        scope.launch {
            player.state.collect { state ->
                syncArtwork(state)
                session.publish(state, _queueState.value, _currentArtwork.value)
                val widgetSig = if (state == null) {
                    "null"
                } else {
                    "${state.itemId}|${state.title}|${state.artist}|${state.playing}|${state.buffering}|${state.error.orEmpty()}"
                }
                if (widgetSig != lastWidgetSignature) {
                    lastWidgetSignature = widgetSig
                    SoundtrailWidgetProvider.refresh(appContext, state)
                }
                handleScrobble(state)
                recordLocalPlayIfNew(state)
                val current = queue.current
                if (state?.completed != true) {
                    advancedPast = null
                    return@collect
                }
                // The song reached its end: hand the next one over, once per finished item.
                if (current == null || state.itemId != current.mediaId) return@collect
                if (advancedPast == current.mediaId) return@collect
                advancedPast = current.mediaId
                if (_sleepTimer.value.mode == SleepTimerMode.END_OF_TRACK) {
                    cancelSleepTimer(silent = true)
                    message("Sleep timer paused at end of track.")
                    return@collect
                }
                val nextIndex = queue.nextIndexForCompletion()
                if (nextIndex != null) startAt(nextIndex)
            }
        }
    }

    private fun recordLocalPlayIfNew(state: NowPlaying?) {
        if (state == null || !state.playing || state.buffering || state.error != null) return
        val key = "${state.itemId}:${state.title}"
        if (lastRecordedPlayKey == key) return
        lastRecordedPlayKey = key
        playHistory.record(state.title, state.artist, state.provider)
    }

    private var sleepVolumeGain = 1f
    private var transitionVolumeGain = 1f
    private var voiceDucked = false
    private var fadeHandoffJob: Job? = null

    private fun applyEffectiveVolume() {
        val base = (sleepVolumeGain * transitionVolumeGain).coerceIn(0f, 1f)
        val target = if (voiceDucked) {
            minOf(base, CarWakeWordPolicy.VOICE_DUCK_GAIN)
        } else {
            base
        }
        player.setVolume(target)
    }

    /**
     * Smoothly fades out active playback before switching to [entries] and gently fades back in.
     * Used for automatic pin arrivals, between-pins trail legs, and Walk Mode stop transitions.
     */
    fun playWithFade(entries: List<QueueEntry>, startIndex: Int = 0) {
        if (entries.isEmpty()) return
        fadeHandoffJob?.cancel()
        val wasPlaying = player.state.value?.playing == true
        if (!wasPlaying) {
            transitionVolumeGain = 1f
            applyEffectiveVolume()
            play(entries, startIndex)
            return
        }
        fadeHandoffJob = scope.launch {
            val steps = PlaybackFadeMath.HANDOFF_STEPS
            val outStepMs = (PlaybackFadeMath.HANDOFF_FADE_OUT_MS / steps).coerceAtLeast(25L)
            val inStepMs = (PlaybackFadeMath.HANDOFF_FADE_IN_MS / steps).coerceAtLeast(25L)
            try {
                for (step in 1..steps) {
                    transitionVolumeGain = PlaybackFadeMath.fadeOutGain(step, steps)
                    applyEffectiveVolume()
                    delay(outStepMs)
                }
                play(entries, startIndex)
                for (step in 1..steps) {
                    transitionVolumeGain = PlaybackFadeMath.fadeInGain(step, steps)
                    applyEffectiveVolume()
                    delay(inStepMs)
                }
            } finally {
                transitionVolumeGain = 1f
                applyEffectiveVolume()
            }
        }
    }

    /** Gently lowers music playback volume while a Car Play wake-word command is spoken or answered. */
    fun setVoiceDucked(ducked: Boolean) {
        if (voiceDucked == ducked) return
        voiceDucked = ducked
        applyEffectiveVolume()
    }

    /** Starts a countdown sleep timer with a smooth volume fade-out over the last 15 seconds. */
    fun setSleepTimerMinutes(minutes: Int) {
        if (minutes <= 0) {
            cancelSleepTimer()
            return
        }
        sleepTimerJob?.cancel()
        sleepVolumeGain = 1f
        applyEffectiveVolume()
        val totalMs = minutes * 60_000L
        val endsAtMs = System.currentTimeMillis() + totalMs
        _sleepTimer.value = SleepTimerState(
            mode = SleepTimerMode.DURATION,
            remainingMs = totalMs,
            totalMs = totalMs,
            fading = false
        )
        sleepTimerJob = scope.launch {
            while (isActive) {
                val remaining = (endsAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
                val gain = SleepTimerMath.volumeForRemaining(remaining)
                val fading = remaining in 1L..SleepTimerMath.FADE_WINDOW_MS
                sleepVolumeGain = gain
                applyEffectiveVolume()
                if (remaining <= 0L) {
                    player.pause()
                    sleepVolumeGain = 1f
                    applyEffectiveVolume()
                    _sleepTimer.value = SleepTimerState()
                    message("Sleep timer finished — playback paused.")
                    break
                }
                _sleepTimer.value = SleepTimerState(
                    mode = SleepTimerMode.DURATION,
                    remainingMs = remaining,
                    totalMs = totalMs,
                    fading = fading
                )
                delay(if (fading) 250L else 500L)
            }
        }
        message("Sleep timer set for $minutes min.")
    }

    /** Configures the sleep timer to pause cleanly when the current song finishes. */
    fun setSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepVolumeGain = 1f
        applyEffectiveVolume()
        _sleepTimer.value = SleepTimerState(mode = SleepTimerMode.END_OF_TRACK)
        message("Sleep timer will pause at end of track.")
    }

    /** Turns off any active sleep timer and restores full volume. */
    fun cancelSleepTimer(silent: Boolean = false) {
        val wasActive = _sleepTimer.value.active
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepVolumeGain = 1f
        applyEffectiveVolume()
        _sleepTimer.value = SleepTimerState()
        if (wasActive && !silent) message("Sleep timer turned off.")
    }

    /** Returns the currently active queue entry (if any) so Quick Pin can pre-fill its details. */
    fun currentEntry(): QueueEntry? = queue.current

    private fun handleScrobble(state: NowPlaying?) {
        if (state == null) {
            if (scrobbleKey != null) {
                scrobbles.playbackPaused()
                scrobbleKey = null
            }
            return
        }
        val key = state.itemId
        if (scrobbleKey != key) {
            scrobbles.trackChanged(key)
            scrobbleKey = key
            scrobbleTickAtMs = 0L
        }
        val track = scrobbleTrack(state)
        when {
            state.error != null || state.buffering -> {
                scrobbles.playbackPaused()
                scrobbleTickAtMs = 0L
            }
            state.playing -> {
                if (scrobbleTickAtMs == 0L) {
                    scrobbles.playbackStarted(track)
                    scrobbleTickAtMs = System.currentTimeMillis()
                } else {
                    val now = System.currentTimeMillis()
                    val delta = now - scrobbleTickAtMs
                    scrobbleTickAtMs = now
                    scrobbles.playbackTick(track, delta, state.durationMs)
                }
            }
            else -> {
                scrobbles.playbackPaused()
                scrobbleTickAtMs = 0L
            }
        }
    }

    private fun scrobbleTrack(state: NowPlaying): ScrobbleTrack {
        val current = queue.current
        val url = current?.url
        val (musicService, originUrl) = when (state.provider) {
            MusicProvider.YOUTUBE_MUSIC -> {
                val vid = url?.let(YouTubeMusicRef::videoId)
                "music.youtube.com" to (vid?.let { "https://music.youtube.com/watch?v=$it" }.orEmpty())
            }
            MusicProvider.JELLYFIN -> "" to ""
            null -> "" to ""
        }
        return ScrobbleTrack(
            key = state.itemId,
            title = state.title,
            artist = state.artist,
            album = "",
            durationMs = state.durationMs,
            musicService = musicService,
            originUrl = originUrl
        )
    }

    // ----- What the app itself plays -----

    /** Plays [entries] from [startIndex]; every surface that starts playback goes through here. */
    fun play(entries: List<QueueEntry>, startIndex: Int = 0) {
        val playable = entries.filter { it.hasSource }
        if (playable.isEmpty()) {
            message("Nothing here can play yet — save a link, or attach audio you own.")
            return
        }
        // Keeping the caller's order matters: the car highlights rows by their place in the
        // queue, so the entry that was tapped has to keep its position after filtering.
        val target = entries.getOrNull(startIndex)
        val requested = target?.let { playable.indexOfFirst { entry -> entry.mediaId == it.mediaId } } ?: 0
        queue.start(playable, if (requested >= 0) requested else 0)
        startToken += 1
        publishQueue()
        startAt(queue.index)
    }

    /** One song on its own: what a search result or a single tap on a pin means. */
    fun playEntry(entry: QueueEntry) = play(listOf(entry), 0)

    fun playPin(pin: MusicPin) = playEntry(pin.toQueueEntry())

    /** Plays an ordered list of Sound Trail stops from [startIndex]. */
    fun playPins(pins: List<MusicPin>, startIndex: Int = 0) {
        play(pins.map { it.toQueueEntry() }, startIndex)
    }

    /** A playlist song plays in the context of its playlist, so next/previous have somewhere to go. */
    fun playPlaylistItem(item: PlaylistItem, playlist: List<PlaylistItem>, playlistName: String = "") {
        play(playlist.map { it.toQueueEntry(playlistName) }, playlist.indexOfFirst { it.id == item.id })
    }

    fun toggle() = player.toggle()

    /** Ends playback and forgets the queue: what the app's bar, the notification and the car all mean. */
    fun stopPlayback() {
        startToken += 1
        queue.clear()
        publishQueue()
        player.stop()
    }

    // ----- What the car, the lockscreen and the headset ask for -----

    override fun play() {
        val state = player.state.value
        when {
            state?.playing == true -> Unit
            state != null -> player.toggle()
            queue.current != null -> startAt(queue.index)
            else -> playFirstFromLibrary()
        }
    }

    override fun pause() {
        if (player.state.value?.playing == true) player.toggle()
    }

    override fun stop() = stopPlayback()

    override fun skipToNext() {
        val nextIndex = queue.nextIndexForSkip()
        when {
            nextIndex != null -> startAt(nextIndex)
            queue.current == null -> playFirstFromLibrary()
            else -> Unit
        }
    }

    override fun skipToPrevious() {
        // The usual car behaviour: back restarts the song that is playing, and only a press
        // once it is already at the start moves on to the song before it.
        if ((player.state.value?.positionMs ?: 0L) > PREVIOUS_RESTARTS_AFTER_MS) {
            player.seekTo(0L)
            return
        }
        if (queue.hasPrevious()) startAt(queue.index - 1) else player.seekTo(0L)
    }

    override fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    /** A tapped row in the car (or an Assistant "play X"). Unplayable ids simply do nothing. */
    override fun playFromMediaId(mediaId: String) {
        val selection = AutoTree.selection(mediaId, pins.all(), playlists.all()) ?: return
        play(selection.entries, selection.index)
    }

    /** A spoken search: matched against the songs already on this phone, never sent anywhere. */
    override fun playFromSearch(query: String) {
        val text = query.trim()
        if (text.isEmpty()) {
            play()
            return
        }
        val selection = AutoTree.search(text, pins.all(), playlists.all())
        if (selection == null) {
            message("Nothing in your library matches \u201C$text\u201D.")
            return
        }
        play(selection.entries, selection.index)
    }

    // ----- Telling the UI and the car what changed -----

    /** Republishes the current moment; used when a car or a controller connects to a live app. */
    fun refresh() {
        _queueState.value = queue.snapshot()
        syncArtwork(player.state.value)
        session.publish(player.state.value, _queueState.value, _currentArtwork.value)
    }

    private fun syncArtwork(state: NowPlaying?) {
        val entry = queue.current
        if (!coverArt.enabled.value || state == null) {
            artworkJob?.cancel()
            artworkJob = null
            loadedArtworkKey = null
            if (_currentArtwork.value != null) {
                _currentArtwork.value = null
                session.publish(state, _queueState.value, null)
            }
            return
        }
        val url = state.coverUrl ?: entry?.url
        val localFile = state.coverLocalFile ?: entry?.localFile
        val key = CoverArtPolicy.cacheKey(url, localFile)
        if (key == null) {
            artworkJob?.cancel()
            artworkJob = null
            loadedArtworkKey = null
            if (_currentArtwork.value != null) {
                _currentArtwork.value = null
                session.publish(state, _queueState.value, null)
            }
            return
        }
        if (key == loadedArtworkKey) return
        artworkJob?.cancel()
        loadedArtworkKey = key
        val cached = coverArt.peek(url, localFile)
        _currentArtwork.value = cached
        session.publish(state, _queueState.value, cached)
        if (cached == null) {
            artworkJob = scope.launch {
                val loaded = coverArt.load(url, localFile)
                if (loadedArtworkKey == key && coverArt.enabled.value) {
                    _currentArtwork.value = loaded
                    session.publish(player.state.value, _queueState.value, loaded)
                }
            }
        }
    }

    fun setLibraryListener(listener: (() -> Unit)?) {
        libraryWatcher = listener
    }

    /** Called after pins, playlists or offline copies change, so open car lists refresh. */
    fun notifyLibraryChanged() {
        runCatching { libraryWatcher?.invoke() }
    }

    fun canSkipNext(): Boolean = queue.canAdvanceNext()

    fun canSkipPrevious(): Boolean = queue.hasPrevious()

    fun toggleShuffle(): Boolean {
        val enabled = queue.toggleShuffle()
        publishQueue()
        return enabled
    }

    fun setShuffle(enabled: Boolean): Boolean {
        queue.setShuffle(enabled)
        publishQueue()
        return queue.shuffleEnabled
    }

    fun cycleRepeatMode(): RepeatMode {
        val next = queue.cycleRepeatMode()
        publishQueue()
        return next
    }

    fun setRepeatMode(mode: RepeatMode): RepeatMode {
        queue.setRepeat(mode)
        publishQueue()
        return queue.repeatMode
    }

    fun jumpToQueueIndex(index: Int) {
        if (index !in queue.entries.indices) return
        startAt(index)
    }

    fun removeFromQueue(index: Int) {
        if (index !in queue.entries.indices) return
        val wasCurrent = index == queue.index
        val wasPlaying = player.state.value != null
        if (!queue.removeAt(index)) return
        if (queue.entries.isEmpty()) {
            stopPlayback()
            return
        }
        publishQueue()
        if (wasCurrent && wasPlaying) {
            startAt(queue.index)
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (queue.moveItem(fromIndex, toIndex)) {
            publishQueue()
        }
    }

    /** Inserts [entry] right after the active song, or starts it immediately if nothing is playing. */
    fun playNext(entry: QueueEntry) {
        if (!entry.hasSource) {
            message("Nothing here can play yet — save a link, or attach audio you own.")
            return
        }
        val idle = player.state.value == null || queue.current == null
        queue.enqueueNext(entry)
        publishQueue()
        if (idle) {
            startAt(queue.index)
        } else {
            message("Playing next: ${entry.title}")
        }
    }

    /** Appends [entry] to the end of the Up Next queue, or starts it if nothing is playing. */
    fun addToQueue(entry: QueueEntry) {
        if (!entry.hasSource) {
            message("Nothing here can play yet — save a link, or attach audio you own.")
            return
        }
        val idle = player.state.value == null || queue.current == null
        queue.enqueueEnd(entry)
        publishQueue()
        if (idle) {
            startAt(queue.index)
        } else {
            message("Added to queue: ${entry.title}")
        }
    }

    // ----- Starting one entry, whatever provider it came from -----

    /**
     * Walks [index] and its neighbours until something actually starts. An entry that cannot
     * play — a song with no link, or a Jellyfin server that is not connected — reports why and
     * the queue moves on.
     */
    private fun startAt(index: Int) {
        val token = ++startToken
        scope.launch {
            var cursor = index
            while (cursor in queue.entries.indices && token == startToken) {
                val entry = queue.moveTo(cursor) ?: return@launch
                publishQueue()
                if (start(entry)) return@launch
                cursor += 1
            }
        }
    }

    private suspend fun start(entry: QueueEntry): Boolean {
        // An attached copy always wins: it plays with no network and no account at all.
        entry.localFile?.let { name ->
            val file = files.fileFor(name)
            if (file != null && file.isFile && file.canRead()) {
                player.playLocalFile(
                    title = entry.title,
                    artist = entry.artist,
                    itemId = entry.mediaId,
                    file = file,
                    provider = entry.provider ?: MusicProvider.JELLYFIN,
                    coverUrl = entry.url,
                    coverLocalFile = name
                )
                return true
            }
        }
        val link = entry.url?.let(MusicLinkParser::parse)
        if (link == null) {
            return fail("${entry.title} has no playable link. Add a song from Jellyfin or YouTube Music, or attach audio you own.")
        }
        return when (link.provider) {
            MusicProvider.JELLYFIN -> startJellyfin(link, entry)
            MusicProvider.YOUTUBE_MUSIC -> startYouTubeMusic(link, entry)
        }
    }

    private fun startJellyfin(link: MusicLink, entry: QueueEntry): Boolean {
        val itemId = JellyfinRef.itemId(link.url)
            ?: return fail("${entry.title} is not a usable Jellyfin link.")
        val playback = jellyfin.playback(itemId)
            ?: return fail("Connect your Jellyfin server in Settings to stream ${entry.title}.")
        player.play(
            title = entry.title,
            artist = entry.artist,
            itemId = entry.mediaId,
            playback = playback,
            coverUrl = link.url
        )
        return true
    }

    private suspend fun startYouTubeMusic(link: MusicLink, entry: QueueEntry): Boolean {
        val videoId = YouTubeMusicRef.videoId(link.url)
            ?: return fail("${entry.title} is not a usable YouTube Music link.")
        player.setBuffering(
            title = entry.title,
            artist = entry.artist,
            itemId = entry.mediaId,
            provider = MusicProvider.YOUTUBE_MUSIC,
            coverUrl = link.url
        )
        return try {
            val playback = youTubeMusic.resolve(videoId)
            // The user may have started something else while we were resolving.
            if (queue.current?.mediaId != entry.mediaId) return false
            player.playSources(
                title = playback.title.ifBlank { entry.title },
                artist = playback.author.ifBlank { entry.artist },
                itemId = entry.mediaId,
                streamSources = playback.sources.map { StreamSource(it.url, it.headers) },
                provider = MusicProvider.YOUTUBE_MUSIC,
                coverUrl = link.url
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = e.message?.takeIf { it.isNotBlank() } ?: "Couldn't play ${entry.title} from YouTube Music."
            if (queue.current?.mediaId == entry.mediaId) {
                player.failBuffering(entry.mediaId, reason)
            }
            fail(reason)
        }
    }

    /** Starts the first thing in the library; what pressing play in the car does with nothing chosen. */
    private fun playFirstFromLibrary() {
        val selection = AutoTree.firstSelection(pins.all(), playlists.all())
        if (selection == null) {
            message("Nothing to play yet — save a pin or add a song to a playlist first.")
            return
        }
        play(selection.entries, selection.index)
    }

    private fun publishQueue() {
        _queueState.value = queue.snapshot()
        session.publish(player.state.value, _queueState.value, _currentArtwork.value)
    }

    /** Publishes a reason playback stopped at this song, and reports that nothing started. */
    private fun fail(reason: String): Boolean {
        message(reason)
        return false
    }

    private fun message(text: String) {
        _messages.tryEmit(text)
    }

}
