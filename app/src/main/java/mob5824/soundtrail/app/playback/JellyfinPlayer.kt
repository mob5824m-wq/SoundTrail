package mob5824.soundtrail.app.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import mob5824.soundtrail.app.integrations.JellyfinPlayback
import mob5824.soundtrail.app.integrations.MusicProvider
import java.io.File

/** One remote stream URL paired with the HTTP headers it requires. */
internal data class StreamSource(
    val url: String,
    val headers: Map<String, String> = emptyMap()
)

/** What the now-playing bar shows. */
internal data class NowPlaying(
    val title: String,
    val artist: String,
    val itemId: String,
    /** Where the song came from; null for a file the listener attached themselves. */
    val provider: MusicProvider? = null,
    val playing: Boolean,
    val buffering: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val error: String? = null,
    /** True once the item has played to its end; a play action rewinds instead of no-oping. */
    val completed: Boolean = false,
    /** Opaque provider link (`ytmusic:track:` or `jellyfin:item:`) for optional cover art. */
    val coverUrl: String? = null,
    /** Stored local audio filename for optional offline embedded cover art. */
    val coverLocalFile: String? = null
)

/**
 * The app's single player: a song from the listener's own Jellyfin server, or an audio file they
 * attached themselves. Both play inside Soundtrail; nothing is handed to another app.
 *
 * The name is historical. This began as a Jellyfin-only player and is now the one player behind
 * every surface the app has — the in-app bar, the notification, the lockscreen and Android Auto —
 * so [PlaybackService] and the view model both still refer to it by this name. The remote-URL and
 * "resolving a stream" paths it grew for the removed streaming services are gone with them: the
 * only sources left are a Jellyfin stream and a local file.
 */
internal class JellyfinPlayer private constructor(context: Context) {
    companion object {
        @Volatile
        private var instance: JellyfinPlayer? = null

        /** The app's single player: the UI and [PlaybackService] must never own two streams. */
        fun shared(context: Context): JellyfinPlayer = instance ?: synchronized(this) {
            instance ?: JellyfinPlayer(context.applicationContext).also { instance = it }
        }
    }

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<NowPlaying?>(null)
    val state: StateFlow<NowPlaying?> = _state.asStateFlow()

    private var player: MediaPlayer? = null
    private var activeDataSource: BufferedHttpMediaDataSource? = null
    private var sources: List<Source> = emptyList()
    private var sourceIndex = 0
    private var ticker: Job? = null
    private var prepareTimeout: Job? = null
    private var focusRequest: AudioFocusRequest? = null
    private var pausedForFocus = false
    private var currentVolume = 1f

    private val prepareTimeoutMs = 12_000L

    private data class Source(
        val uri: String? = null,
        val file: File? = null,
        val headers: Map<String, String> = emptyMap()
    )

    /** Starts an item from its resolved stream URLs, trying the direct stream before transcoding. */
    fun play(
        title: String,
        artist: String,
        itemId: String,
        playback: JellyfinPlayback,
        coverUrl: String? = null
    ) {
        release()
        sources = playback.urls.map { url ->
            Source(uri = url, headers = mapOf("Authorization" to playback.authorization, "Accept" to "*/*"))
        }
        sourceIndex = 0
        _state.value = NowPlaying(
            title = title, artist = artist, itemId = itemId,
            provider = MusicProvider.JELLYFIN,
            playing = false, buffering = true, positionMs = 0, durationMs = 0,
            coverUrl = coverUrl
        )
        openCurrentSource()
        PlaybackService.ensureStarted(appContext)
    }

    /** Plays a local file stored in private app storage (imported audio or offline cache). */
    fun playLocalFile(
        title: String,
        artist: String,
        itemId: String,
        file: File,
        provider: MusicProvider?,
        coverUrl: String? = null,
        coverLocalFile: String? = file.name
    ) {
        if (!file.isFile || !file.canRead()) {
            _state.value = NowPlaying(
                title = title, artist = artist, itemId = itemId,
                provider = provider,
                playing = false, buffering = false, positionMs = 0, durationMs = 0,
                error = "That local audio file is missing.",
                coverUrl = coverUrl,
                coverLocalFile = coverLocalFile
            )
            return
        }
        release()
        sources = listOf(Source(file = file))
        sourceIndex = 0
        _state.value = NowPlaying(
            title = title, artist = artist, itemId = itemId,
            provider = provider,
            playing = false, buffering = true, positionMs = 0, durationMs = 0,
            coverUrl = coverUrl,
            coverLocalFile = coverLocalFile
        )
        openCurrentSource()
        PlaybackService.ensureStarted(appContext)
    }

    /** Shows buffering state while a stream is being resolved. */
    fun setBuffering(
        title: String,
        artist: String,
        itemId: String,
        provider: MusicProvider?,
        coverUrl: String? = null
    ) {
        release()
        sources = emptyList()
        sourceIndex = 0
        _state.value = NowPlaying(
            title = title, artist = artist, itemId = itemId,
            provider = provider,
            playing = false, buffering = true, positionMs = 0, durationMs = 0,
            coverUrl = coverUrl
        )
        PlaybackService.ensureStarted(appContext)
    }

    /** Clears a buffering placeholder with an error when stream resolution fails before playback starts. */
    fun failBuffering(itemId: String, message: String) {
        val current = _state.value ?: return
        if (current.itemId != itemId || !current.buffering) return
        fail(message)
    }

    /** Generic: list of URLs with shared optional headers, tries each in order (for fallback). */
    fun playUrls(
        title: String,
        artist: String,
        itemId: String,
        urls: List<String>,
        provider: MusicProvider,
        headers: Map<String, String> = emptyMap()
    ) = playSources(
        title = title,
        artist = artist,
        itemId = itemId,
        streamSources = urls.map { StreamSource(it, headers) },
        provider = provider
    )

    /** Plays ordered stream candidates, each carrying its own HTTP headers, falling back on error or stall. */
    fun playSources(
        title: String,
        artist: String,
        itemId: String,
        streamSources: List<StreamSource>,
        provider: MusicProvider,
        coverUrl: String? = null
    ) {
        if (streamSources.isEmpty()) {
            _state.value = NowPlaying(
                title = title, artist = artist, itemId = itemId,
                provider = provider,
                playing = false, buffering = false, positionMs = 0, durationMs = 0,
                error = "No playable audio URL for this song.",
                coverUrl = coverUrl
            )
            return
        }
        release()
        sources = streamSources.map { Source(uri = it.url, headers = it.headers) }
        sourceIndex = 0
        _state.value = NowPlaying(
            title = title, artist = artist, itemId = itemId,
            provider = provider,
            playing = false, buffering = true, positionMs = 0, durationMs = 0,
            coverUrl = coverUrl
        )
        openCurrentSource()
        PlaybackService.ensureStarted(appContext)
    }

    /** Sets linear playback gain in 0f..1f (used by the sleep timer's gentle fade-out). */
    fun setVolume(gain: Float) {
        currentVolume = gain.coerceIn(0f, 1f)
        runCatching { player?.setVolume(currentVolume, currentVolume) }
    }

    /** Pauses active playback without clearing the now-playing bar. */
    fun pause() {
        val media = player ?: return
        val current = _state.value ?: return
        if (!current.playing) return
        media.pause()
        ticker?.cancel()
        _state.update { it?.copy(playing = false, positionMs = media.currentPosition.toLong()) }
    }

    fun toggle() {
        val media = player ?: return
        val current = _state.value ?: return
        if (current.error != null || current.buffering) return
        if (current.playing) {
            media.pause()
            ticker?.cancel()
            _state.update { it?.copy(playing = false, positionMs = media.currentPosition.toLong()) }
        } else {
            if (currentVolume < 0.05f) setVolume(1f)
            requestFocus()
            if (current.completed) media.seekTo(0)
            media.start()
            _state.update { it?.copy(playing = true, completed = false) }
            startTicker()
            PlaybackService.ensureStarted(appContext)
        }
    }

    /**
     * Moves within the item that is playing. This is what the car's scrubber, the lockscreen
     * and a "previous" press that restarts the song all land on; the bar follows through
     * [state] like it does for every other change.
     */
    fun seekTo(positionMs: Long) {
        val media = player ?: return
        val current = _state.value ?: return
        val limit = current.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = positionMs.coerceIn(0L, limit)
        runCatching { media.seekTo(target.toInt()) }
        ticker?.cancel()
        _state.update { it?.copy(positionMs = target, completed = false) }
        if (current.playing) startTicker()
    }

    /** Stops playback and clears the bar. */
    fun stop() {
        release()
        _state.value = null
    }

    private fun openCurrentSource() {
        val src = sources.getOrNull(sourceIndex)
        if (src == null) {
            fail(noSourceMessage("Couldn't stream this song. It may have been moved on the server."))
            return
        }
        val media = MediaPlayer()
        player = media
        try {
            media.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            when {
                src.file != null -> {
                    media.setDataSource(src.file.absolutePath)
                }
                src.uri != null -> {
                    val useBufferedRange = src.uri.startsWith("https://") &&
                        !src.uri.contains(".m3u8") &&
                        src.headers.keys.any { it.equals("Range", ignoreCase = true) }
                    if (useBufferedRange) {
                        val ds = BufferedHttpMediaDataSource(src.uri, src.headers)
                        activeDataSource = ds
                        media.setDataSource(ds)
                    } else if (src.headers.isNotEmpty()) {
                        media.setDataSource(appContext, Uri.parse(src.uri), src.headers)
                    } else {
                        media.setDataSource(src.uri)
                    }
                }
                else -> {
                    fail("No audio source for this song.")
                    return
                }
            }
            media.setOnPreparedListener { prepared ->
                if (player !== prepared) return@setOnPreparedListener
                prepareTimeout?.cancel()
                prepareTimeout = null
                runCatching { prepared.setVolume(currentVolume, currentVolume) }
                prepared.start()
                requestFocus()
                _state.update {
                    it?.copy(playing = true, buffering = false, durationMs = prepared.duration.coerceAtLeast(0).toLong())
                }
                startTicker()
            }
            media.setOnCompletionListener { finished ->
                if (player !== finished) return@setOnCompletionListener
                ticker?.cancel()
                _state.update {
                    it?.copy(
                        playing = false,
                        positionMs = finished.duration.coerceAtLeast(0).toLong(),
                        completed = true
                    )
                }
            }
            media.setOnErrorListener { failed, _, _ ->
                if (player !== failed) return@setOnErrorListener true
                advancePastFailure(failed)
                true
            }
            if (src.uri != null) {
                prepareTimeout?.cancel()
                prepareTimeout = scope.launch {
                    delay(prepareTimeoutMs)
                    if (player === media) {
                        advancePastFailure(media)
                    }
                }
            }
            media.prepareAsync()
        } catch (_: Exception) {
            advancePastFailure(media)
        }
    }

    private fun advancePastFailure(failed: MediaPlayer) {
        if (player !== failed) {
            runCatching {
                failed.reset()
                failed.release()
            }
            return
        }
        prepareTimeout?.cancel()
        prepareTimeout = null
        // Close any active MediaDataSource first so a blocked readAt() wakes up before release().
        runCatching { activeDataSource?.close() }
        activeDataSource = null
        runCatching {
            failed.reset()
            failed.release()
        }
        player = null
        sourceIndex += 1
        if (sourceIndex < sources.size) {
            openCurrentSource()
        } else {
            fail(noSourceMessage("Couldn't stream this song. The server may be offline or the file unplayable here."))
        }
    }

    /**
     * The reason nothing played, worded for the source that was actually attempted: a song from
     * the listener's Jellyfin server, or a file they attached themselves.
     */
    private fun noSourceMessage(streamed: String): String =
        if (_state.value?.provider == null) {
            "Couldn't play that audio file. It may have been removed or renamed on this device."
        } else {
            streamed
        }

    private fun fail(message: String) {
        ticker?.cancel()
        abandonFocus()
        _state.update { it?.copy(playing = false, buffering = false, error = message) }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive && _state.value?.playing == true) {
                player?.let { media ->
                    val position = media.currentPosition.toLong()
                    _state.update { it?.copy(positionMs = position) }
                }
                delay(500)
            }
        }
    }

    private fun release() {
        ticker?.cancel()
        ticker = null
        prepareTimeout?.cancel()
        prepareTimeout = null
        runCatching { activeDataSource?.close() }
        activeDataSource = null
        runCatching {
            player?.reset()
            player?.release()
        }
        player = null
        sources = emptyList()
        sourceIndex = 0
        pausedForFocus = false
        abandonFocus()
    }

    // ----- Audio focus: pause for calls and other players, then resume when it is polite -----

    private fun requestFocus() {
        val manager = audioManager ?: return
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> scope.launch { pauseForFocus(resumeLater = false) }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ->
                        scope.launch { pauseForFocus(resumeLater = true) }
                    AudioManager.AUDIOFOCUS_GAIN -> scope.launch { resumeAfterFocus() }
                }
            }
            .build()
            .also { focusRequest = it }
        runCatching { manager.requestAudioFocus(request) }
    }

    private fun pauseForFocus(resumeLater: Boolean) {
        val media = player ?: return
        if (_state.value?.playing != true) return
        pausedForFocus = resumeLater
        media.pause()
        ticker?.cancel()
        _state.update { it?.copy(playing = false, positionMs = media.currentPosition.toLong()) }
    }

    private fun resumeAfterFocus() {
        val media = player ?: return
        if (!pausedForFocus || _state.value?.playing == true) return
        pausedForFocus = false
        media.start()
        _state.update { it?.copy(playing = true) }
        startTicker()
    }

    private fun abandonFocus() {
        val manager = audioManager ?: return
        focusRequest?.let { runCatching { manager.abandonAudioFocusRequest(it) } }
    }
}
