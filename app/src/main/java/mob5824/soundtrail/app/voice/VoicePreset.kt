package mob5824.soundtrail.app.voice

/**
 * Three on-device voice styles for spoken replies.
 *
 * Every option runs strictly locally on the phone's own text-to-speech engine — network-only
 * voices are never selected. When the device has multiple offline voices installed for the active
 * language, each preset maps to a distinct top-ranked local voice; when fewer local voices are
 * installed, the preset falls back to the best local voice with tuned pitch and pacing so all
 * three options remain noticeably distinct and natural.
 */
internal enum class VoicePreset(
    val key: String,
    val label: String,
    val description: String,
    val slotIndex: Int,
    val speechRate: Float,
    val pitch: Float,
    val fallbackSpeechRate: Float,
    val fallbackPitch: Float
) {
    WARM(
        key = "warm",
        label = "Warm",
        description = "Natural, relaxed everyday voice",
        slotIndex = 0,
        speechRate = 0.94f,
        pitch = 0.98f,
        fallbackSpeechRate = 0.94f,
        fallbackPitch = 0.98f
    ),
    BRIGHT(
        key = "bright",
        label = "Bright",
        description = "Clear, upbeat voice for quick replies",
        slotIndex = 1,
        speechRate = 1.01f,
        pitch = 1.04f,
        fallbackSpeechRate = 1.04f,
        fallbackPitch = 1.11f
    ),
    CALM(
        key = "calm",
        label = "Calm",
        description = "Steady, deeper voice for relaxed listening",
        slotIndex = 2,
        speechRate = 0.90f,
        pitch = 0.91f,
        fallbackSpeechRate = 0.88f,
        fallbackPitch = 0.84f
    );

    companion object {
        const val PREVIEW_LINE =
            "Hi, I'm Sound Trail. Tell me where you're headed or what you'd like to hear."

        fun fromKey(raw: String?): VoicePreset {
            val clean = raw?.trim().orEmpty()
            return entries.firstOrNull { it.key.equals(clean, ignoreCase = true) } ?: WARM
        }
    }
}

/** Pure mirror of `android.speech.tts.Voice` metadata so voice ranking can be unit-tested on JVM. */
internal data class LocalVoiceCandidate(
    val name: String,
    val language: String,
    val country: String,
    val quality: Int,
    val latency: Int,
    val networkRequired: Boolean,
    val notInstalled: Boolean = false
)

/** Resolved on-device voice configuration applied to `TextToSpeech`. */
internal data class VoiceSelection(
    val voiceName: String?,
    val speechRate: Float,
    val pitch: Float,
    val usesDistinctVoice: Boolean
)

/**
 * Pure policy for picking high-quality offline voices and smoothing spoken phrasing.
 */
internal object VoiceSelectionPolicy {

    /**
     * Ranks installed, strictly offline voices matching [targetLanguage], best quality first.
     * Any voice that requires a network connection or is not installed on-device is excluded.
     */
    fun rankLocalVoices(
        candidates: List<LocalVoiceCandidate>,
        targetLanguage: String,
        targetCountry: String
    ): List<LocalVoiceCandidate> {
        val lang = targetLanguage.trim()
        val country = targetCountry.trim()
        if (lang.isEmpty()) return emptyList()
        return candidates
            .asSequence()
            .filter { !it.networkRequired && !it.notInstalled }
            .filter { it.language.equals(lang, ignoreCase = true) }
            .sortedWith(
                compareByDescending<LocalVoiceCandidate> {
                    country.isNotEmpty() && it.country.equals(country, ignoreCase = true)
                }
                    .thenByDescending { it.quality }
                    .thenByDescending { naturalVoiceBonus(it.name) }
                    .thenBy { it.latency }
                    .thenBy { it.name }
            )
            .toList()
    }

    /**
     * Picks the best local voice and tuning for [preset].
     */
    fun select(
        preset: VoicePreset,
        candidates: List<LocalVoiceCandidate>,
        targetLanguage: String,
        targetCountry: String
    ): VoiceSelection {
        val ranked = rankLocalVoices(candidates, targetLanguage, targetCountry)
        if (ranked.isEmpty()) {
            return VoiceSelection(
                voiceName = null,
                speechRate = preset.fallbackSpeechRate,
                pitch = preset.fallbackPitch,
                usesDistinctVoice = false
            )
        }
        val distinct = preset.slotIndex < ranked.size
        val picked = if (distinct) ranked[preset.slotIndex] else ranked.first()
        return VoiceSelection(
            voiceName = picked.name,
            speechRate = if (distinct) preset.speechRate else preset.fallbackSpeechRate,
            pitch = if (distinct) preset.pitch else preset.fallbackPitch,
            usesDistinctVoice = distinct
        )
    }

    /**
     * Cleans UI punctuation so the on-device speech engine pauses naturally instead of reading
     * punctuation glyphs or running words together.
     */
    fun prepareSpokenText(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed
            .replace(SOUNDTRAIL_WORD, "Sound Trail")
            .replace(" · ", ", ")
            .replace("·", ", ")
            .replace(" — ", ", ")
            .replace("—", ", ")
            .replace(WHITESPACE, " ")
            .trim()
    }

    private fun naturalVoiceBonus(name: String): Int {
        val lower = name.lowercase()
        if (lower.contains("network")) return -10
        var score = 0
        if (lower.contains("local")) score += 2
        if (lower.contains("neural") || lower.contains("natural") || lower.contains("wavenet")) {
            score += 3
        }
        if (lower.contains("hd") || lower.contains("hq")) score += 1
        return score
    }

    private val SOUNDTRAIL_WORD = Regex("\\bsoundtrail\\b", RegexOption.IGNORE_CASE)
    private val WHITESPACE = Regex("\\s+")
}
