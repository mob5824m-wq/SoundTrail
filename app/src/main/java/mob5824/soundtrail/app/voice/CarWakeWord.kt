package mob5824.soundtrail.app.voice

import android.speech.SpeechRecognizer
import mob5824.soundtrail.app.playback.RepeatMode
import java.util.Locale

/**
 * Result of evaluating one recognized phrase during Car Play hands-free listening.
 */
internal sealed interface WakeWordMatch {
    /** Ambient speech or background audio with no wake word while in standby. */
    data object Ignored : WakeWordMatch

    /** The listener said "Sound Trail" / "SoundTrail" alone to arm the command window. */
    data object WakeOnly : WakeWordMatch

    /** The listener cancelled an armed wake-word prompt ("never mind", "cancel"). */
    data object Cancelled : WakeWordMatch

    /** A concrete voice request ready to execute. */
    data class Command(val request: String) : WakeWordMatch
}

/**
 * Hands-free transport and quick-action commands for Car Play mode so saying "Sound Trail, pause"
 * or "SoundTrail, next song" controls the player rather than searching for a song named "Pause".
 */
internal sealed interface CarVoiceCommand {
    data object Pause : CarVoiceCommand
    data object Resume : CarVoiceCommand
    data object Stop : CarVoiceCommand
    data object Next : CarVoiceCommand
    data object Previous : CarVoiceCommand
    /** Null toggles shuffle; non-null sets it explicitly. */
    data class SetShuffle(val enabled: Boolean?) : CarVoiceCommand
    data class SetRepeat(val mode: RepeatMode) : CarVoiceCommand
    data object WhatsPlaying : CarVoiceCommand
    data object PinCurrentSong : CarVoiceCommand
    data object StopListening : CarVoiceCommand
}

/** Live state of the Car Play always-listening foreground service. */
internal enum class CarWakePhase {
    OFF,
    /** Waiting quietly for "Sound Trail" or "SoundTrail". */
    STANDBY,
    /** Heard the wake word; listening for the follow-up request. */
    ARMED,
    /** Resolving and starting the requested music or action. */
    PROCESSING,
    /** Temporarily paused from the notification or while manual mic capture runs. */
    PAUSED
}

internal data class CarWakeStatus(
    val active: Boolean = false,
    val phase: CarWakePhase = CarWakePhase.OFF,
    val onDeviceRecognizer: Boolean = false,
    val partialTranscript: String = "",
    val lastCommand: String = "",
    val lastReply: String? = null,
    val error: String? = null
)

/**
 * Pure, JVM-tested wake-word detector and car command policy for hands-free Car Play mode.
 *
 * Recognizes both `"Sound Trail"` (two words) and `"SoundTrail"` (one word, or hyphenated), with
 * optional conversational prefixes (`"Hey"`, `"OK"`, `"Okay"`, `"Hi"`), whether spoken in one
 * breath (`"Sound Trail, play Midnight City"`) or in two steps (`"SoundTrail"` followed within
 * [ARMED_WINDOW_MS] by `"I'm going to Sunset Overlook"`).
 */
internal object CarWakeWordPolicy {

    /** How long after saying a bare "Sound Trail" the next phrase is taken directly as the command. */
    const val ARMED_WINDOW_MS = 10_000L

    /** Ducking gain applied to music playback while a wake-word command is being spoken. */
    const val VOICE_DUCK_GAIN = 0.22f

    private val wakeWordPattern = Regex(
        "(?:^|\\b)(?:(?:hey|ok|okay|hi|yo)\\s+)?sound\\s*-?\\s*trails?\\b",
        RegexOption.IGNORE_CASE
    )

    private val leadingWakeRepeat = Regex(
        "^(?:(?:uh|um|er|ah|please)[\\s,:;-]+)*(?:(?:hey|ok|okay|hi|yo)[\\s,:;-]+)?sound\\s*-?\\s*trails?\\b",
        RegexOption.IGNORE_CASE
    )

    private val leadingHesitation = Regex(
        "^(?:uh|um|er|ah)\\b[\\s,:;-]*",
        RegexOption.IGNORE_CASE
    )

    private val whitespace = Regex("\\s+")
    private val nonWord = Regex("[^a-z0-9'\\s]+")

    private val cancelPhrases = setOf(
        "cancel", "never mind", "nevermind", "nothing", "dismiss", "forget it"
    )

    private val pausePhrases = setOf(
        "pause", "pause music", "pause the music", "pause playback", "pause song", "pause the song", "hold on"
    )
    private val resumePhrases = setOf(
        "resume", "resume music", "resume the music", "resume playback", "unpause",
        "continue", "continue playing", "keep playing", "play"
    )
    private val stopPhrases = setOf(
        "stop", "stop music", "stop the music", "stop playing", "stop playback"
    )
    private val nextPhrases = setOf(
        "next", "next song", "next track", "next one", "skip", "skip song",
        "skip track", "skip this", "skip this song", "skip this track", "play next", "play next song"
    )
    private val previousPhrases = setOf(
        "previous", "previous song", "previous track", "last song", "last track",
        "go back", "back", "play previous", "play previous song"
    )
    private val whatsPlayingPhrases = setOf(
        "what's playing", "whats playing", "what is playing", "what song is this",
        "what track is this", "what's this song", "whats this song", "who sings this", "who is this"
    )
    private val pinCurrentPhrases = setOf(
        "pin this", "pin this song", "pin this track", "pin current song", "pin song",
        "pin here", "pin song here", "save a pin", "save a pin here", "drop a pin", "drop a pin here"
    )
    private val stopListeningPhrases = setOf(
        "stop listening", "turn off car play", "turn off carplay", "turn off car mode",
        "exit car play", "exit carplay", "exit car mode", "disable wake word", "turn off wake word"
    )

    /** True when [partial] already contains "Sound Trail" or "SoundTrail". */
    fun containsWakeWord(partial: String): Boolean {
        val cleaned = cleanTranscript(partial)
        return cleaned.isNotEmpty() && wakeWordPattern.containsMatchIn(cleaned)
    }

    /**
     * Evaluates a completed speech transcript against the wake word and [armed] window state.
     */
    fun evaluateUtterance(transcript: String, armed: Boolean): WakeWordMatch {
        val cleaned = cleanTranscript(transcript)
        if (cleaned.isEmpty()) return WakeWordMatch.Ignored

        val firstWake = wakeWordPattern.find(cleaned)
        if (firstWake != null) {
            var tail = trimCommandPunctuation(cleaned.substring(firstWake.range.last + 1))
            var strippedRepeat = true
            while (strippedRepeat && tail.isNotEmpty()) {
                val repeated = leadingWakeRepeat.find(tail)
                if (repeated != null) {
                    tail = trimCommandPunctuation(tail.substring(repeated.range.last + 1))
                } else {
                    strippedRepeat = false
                }
            }
            tail = trimCommandPunctuation(leadingHesitation.replace(tail, ""))
            if (tail.isEmpty()) return WakeWordMatch.WakeOnly
            if (normalizeControl(tail) in cancelPhrases) return WakeWordMatch.Cancelled
            return WakeWordMatch.Command(tail)
        }

        if (!armed) return WakeWordMatch.Ignored

        val direct = trimCommandPunctuation(leadingHesitation.replace(cleaned, ""))
        if (direct.isEmpty()) return WakeWordMatch.Ignored
        if (normalizeControl(direct) in cancelPhrases) return WakeWordMatch.Cancelled
        return WakeWordMatch.Command(direct)
    }

    /**
     * Recognizes immediate car transport/pin commands before falling back to library & catalogue
     * search, destination matching, community playlists, and mood mixes.
     */
    fun parseControlCommand(request: String): CarVoiceCommand? {
        val norm = normalizeControl(request)
            .removePrefix("please ")
            .removeSuffix(" please")
            .removeSuffix(" right now")
            .removeSuffix(" now")
            .trim()
        if (norm.isEmpty()) return null

        return when {
            norm in stopListeningPhrases -> CarVoiceCommand.StopListening
            norm in pausePhrases -> CarVoiceCommand.Pause
            norm in resumePhrases -> CarVoiceCommand.Resume
            norm in stopPhrases -> CarVoiceCommand.Stop
            norm in nextPhrases -> CarVoiceCommand.Next
            norm in previousPhrases -> CarVoiceCommand.Previous
            norm in whatsPlayingPhrases -> CarVoiceCommand.WhatsPlaying
            norm in pinCurrentPhrases -> CarVoiceCommand.PinCurrentSong
            norm == "shuffle on" || norm == "turn on shuffle" || norm == "enable shuffle" || norm == "turn shuffle on" ->
                CarVoiceCommand.SetShuffle(true)
            norm == "shuffle off" || norm == "turn off shuffle" || norm == "disable shuffle" || norm == "turn shuffle off" ->
                CarVoiceCommand.SetShuffle(false)
            norm == "shuffle" || norm == "toggle shuffle" ->
                CarVoiceCommand.SetShuffle(null)
            norm == "repeat one" || norm == "repeat 1" || norm == "repeat song" ||
                norm == "repeat this song" || norm == "loop song" || norm == "loop this song" ->
                CarVoiceCommand.SetRepeat(RepeatMode.ONE)
            norm == "repeat all" || norm == "repeat queue" || norm == "repeat playlist" || norm == "loop all" ->
                CarVoiceCommand.SetRepeat(RepeatMode.ALL)
            norm == "repeat off" || norm == "turn off repeat" || norm == "turn repeat off" ||
                norm == "disable repeat" || norm == "no repeat" || norm == "stop repeating" ->
                CarVoiceCommand.SetRepeat(RepeatMode.OFF)
            else -> null
        }
    }

    /**
     * Delay in milliseconds before starting the next listen cycle after a recognizer error, or
     * `null` when listening must stop rather than retry (for example, revoked mic permission).
     */
    fun restartDelayMs(errorCode: Int, consecutiveFailures: Int): Long? {
        val step = consecutiveFailures.coerceIn(0, 4)
        return when (errorCode) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> null
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 250L
            SpeechRecognizer.ERROR_CLIENT -> 450L
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_AUDIO -> (1_200L shl step).coerceAtMost(6_000L)
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> (1_500L shl step).coerceAtMost(10_000L)
            else -> (1_000L shl step).coerceAtMost(6_000L)
        }
    }

    private fun cleanTranscript(raw: String): String = raw
        .replace('\u2018', '\'')
        .replace('\u2019', '\'')
        .replace('\u201B', '\'')
        .replace('\u201C', '"')
        .replace('\u201D', '"')
        .replace(whitespace, " ")
        .trim()

    private fun trimCommandPunctuation(raw: String): String =
        raw.trim(' ', ',', '.', '!', '?', ';', ':', '"', '\'', '-', '\u2014', '\u2013')

    private fun normalizeControl(raw: String): String =
        cleanTranscript(raw)
            .lowercase(Locale.ROOT)
            .replace(nonWord, " ")
            .replace(whitespace, " ")
            .trim()
}
