package mob5824.soundtrail.app.voice

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * Speaks a line back to the listener — the AI's reading of a request, mostly — through the
 * phone's own text-to-speech engine.
 *
 * Building the engine is asynchronous and its language is only known once it settles, so
 * [onAvailabilityChanged] reports whether this phone can speak, and [say] before that is
 * quietly dropped rather than queued onto an engine that may never arrive. Construct this on
 * the main thread and call [shutdown] when the surface that owns it goes away.
 *
 * The words are spoken by the phone's own engine; nothing leaves the device to say them.
 */
internal class VoiceSpeaker(
    context: Context,
    initialPreset: VoicePreset = VoicePreset.WARM
) {

    private val main = Handler(Looper.getMainLooper())

    private var engine: TextToSpeech? = null
    private var settled = false
    private var usable = false
    private var closed = false
    private var currentPreset: VoicePreset = initialPreset
    private var utteranceNonce = 0
    private val watchers = mutableListOf<(Boolean) -> Unit>()
    private val pendingCallbacks = LinkedHashMap<String, () -> Unit>()

    init {
        val created = runCatching {
            TextToSpeech(context.applicationContext) { status ->
                // The engine calls back on an arbitrary thread; settle it on the main one, and
                // late enough that the field below has been assigned.
                main.post { settle(status == TextToSpeech.SUCCESS) }
            }
        }.getOrNull()
        engine = created
        if (created == null) main.post { settle(false) }
    }

    /** True once the engine speaks this phone's language — false hides the speaker button. */
    val available: Boolean
        get() = usable && !closed

    /**
     * Reports availability. Called as soon as the engine settles, or immediately when it
     * already has; a surface that builds after the engine is ready still finds out.
     */
    fun onAvailabilityChanged(listener: (Boolean) -> Unit) {
        main.post {
            when {
                closed -> listener(false)
                settled -> listener(usable)
                else -> watchers += listener
            }
        }
    }

    /**
     * Switches to one of the three local voice presets. If the TTS engine is still initializing,
     * the chosen preset is remembered and applied as soon as the engine settles.
     */
    fun setVoicePreset(preset: VoicePreset) {
        main.post {
            if (closed) return@post
            currentPreset = preset
            val engine = engine
            if (usable && engine != null) {
                applyVoicePreset(engine, preset)
            }
        }
    }

    /**
     * Applies [preset] immediately and speaks a short sample line so the listener can compare
     * the three on-device voices right in Settings.
     */
    fun preview(preset: VoicePreset) {
        main.post {
            if (closed) return@post
            currentPreset = preset
            val engine = engine
            if (usable && engine != null) {
                applyVoicePreset(engine, preset)
            }
            say(VoicePreset.PREVIEW_LINE, interrupt = true)
        }
    }

    /**
     * Says [text] out loud. [interrupt] flushes whatever is being said; otherwise the line
     * queues behind it. [onFinished], when supplied, is invoked on the main thread once speech
     * completes (or immediately when speech cannot start).
     */
    fun say(text: String, interrupt: Boolean = true, onFinished: (() -> Unit)? = null) {
        main.post {
            val engine = engine
            val spoken = VoiceSelectionPolicy.prepareSpokenText(text)
            if (engine == null || !usable || closed || spoken.isBlank()) {
                onFinished?.invoke()
                return@post
            }
            if (interrupt) flushPendingCallbacks()
            val id = "$UTTERANCE_ID-${++utteranceNonce}"
            if (onFinished != null) {
                var invoked = false
                val once: () -> Unit = {
                    if (!invoked) {
                        invoked = true
                        onFinished()
                    }
                }
                pendingCallbacks[id] = once
                val timeoutMs = (1_500L + spoken.length * 90L).coerceAtMost(15_000L)
                main.postDelayed({ pendingCallbacks.remove(id)?.invoke() }, timeoutMs)
            }
            val mode = if (interrupt) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val rc = runCatching { engine.speak(spoken, mode, null, id) }.getOrDefault(TextToSpeech.ERROR)
            if (rc == TextToSpeech.ERROR) {
                pendingCallbacks.remove(id)?.invoke()
            }
        }
    }

    /** Stops mid-sentence; the engine stays ready for the next line. */
    fun stop() {
        main.post {
            runCatching { engine?.stop() }
            flushPendingCallbacks()
        }
    }

    /** Stops and releases the engine. Every [say] after this does nothing. */
    fun shutdown() {
        main.post {
            closed = true
            usable = false
            watchers.clear()
            val engine = engine
            this.engine = null
            runCatching { engine?.stop() }
            runCatching { engine?.shutdown() }
            flushPendingCallbacks()
        }
    }

    private fun flushPendingCallbacks() {
        if (pendingCallbacks.isEmpty()) return
        val callbacks = pendingCallbacks.values.toList()
        pendingCallbacks.clear()
        callbacks.forEach { it() }
    }

    /**
     * Decides once whether this engine can speak. A phone can have an engine and still lack the
     * language, which is reported as missing data rather than an error — both mean "hide the
     * button" rather than "fail when pressed".
     */
    private fun settle(ok: Boolean) {
        if (settled) return
        settled = true
        val engine = engine
        usable = ok && engine != null && speaksThisPhone(engine)
        if (usable && engine != null) {
            runCatching {
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            }
            applyVoicePreset(engine, currentPreset)
            runCatching {
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId != null) {
                            main.post { pendingCallbacks.remove(utteranceId)?.invoke() }
                        }
                    }
                    @Deprecated("Required by UtteranceProgressListener")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId != null) {
                            main.post { pendingCallbacks.remove(utteranceId)?.invoke() }
                        }
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (utteranceId != null) {
                            main.post { pendingCallbacks.remove(utteranceId)?.invoke() }
                        }
                    }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        if (utteranceId != null) {
                            main.post { pendingCallbacks.remove(utteranceId)?.invoke() }
                        }
                    }
                })
            }
        }
        watchers.forEach { it(usable) }
        watchers.clear()
    }

    private fun speaksThisPhone(engine: TextToSpeech): Boolean {
        val language = runCatching { engine.setLanguage(Locale.getDefault()) }.getOrNull()
        return language != TextToSpeech.LANG_MISSING_DATA && language != TextToSpeech.LANG_NOT_SUPPORTED
    }

    /**
     * Picks the best strictly local voice for [preset] and applies its natural pacing and pitch.
     * Network-only voices are never selected.
     */
    private fun applyVoicePreset(engine: TextToSpeech, preset: VoicePreset) {
        val locale = Locale.getDefault()
        val voices: List<Voice> = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        val candidates = voices.mapNotNull { voice ->
            val voiceLocale = voice.locale ?: return@mapNotNull null
            val notInstalled = runCatching {
                voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true
            }.getOrDefault(false)
            LocalVoiceCandidate(
                name = voice.name,
                language = voiceLocale.language,
                country = voiceLocale.country,
                quality = voice.quality,
                latency = voice.latency,
                networkRequired = voice.isNetworkConnectionRequired,
                notInstalled = notInstalled
            )
        }
        val selection = VoiceSelectionPolicy.select(
            preset = preset,
            candidates = candidates,
            targetLanguage = locale.language,
            targetCountry = locale.country
        )
        val matched = selection.voiceName?.let { name -> voices.firstOrNull { it.name == name } }
        if (matched != null) {
            runCatching { engine.voice = matched }
        }
        runCatching { engine.setSpeechRate(selection.speechRate) }
        runCatching { engine.setPitch(selection.pitch) }
    }

    private companion object {
        const val UTTERANCE_ID = "soundtrail"
    }
}
