package mob5824.soundtrail.app.playback

import java.util.Locale

internal enum class SleepTimerMode {
    OFF,
    DURATION,
    END_OF_TRACK
}

/** Snapshot of the playback sleep timer shown in the now-playing controls. */
internal data class SleepTimerState(
    val mode: SleepTimerMode = SleepTimerMode.OFF,
    val remainingMs: Long = 0L,
    val totalMs: Long = 0L,
    val fading: Boolean = false
) {
    val active: Boolean get() = mode != SleepTimerMode.OFF
}

/**
 * Pure sleep-timer fade curve and formatting math, kept free of Android types so unit tests
 * verify the fade-out ramp directly.
 */
internal object SleepTimerMath {
    /** Final window over which volume smoothly ramps down to silence before pausing. */
    const val FADE_WINDOW_MS = 15_000L

    /** Quick-pick timer presets shown in the sleep timer sheet (in minutes). */
    val presetMinutes: List<Int> = listOf(15, 30, 45, 60)

    /**
     * Returns the MediaPlayer linear volume gain in `0f..1f` for [remainingMs].
     *
     * Stays at full volume (`1f`) until entering the final [fadeWindowMs] window, then eases
     * gently downward using a quadratic curve so the last seconds feel natural rather than abrupt.
     */
    fun volumeForRemaining(remainingMs: Long, fadeWindowMs: Long = FADE_WINDOW_MS): Float {
        if (remainingMs <= 0L) return 0f
        if (fadeWindowMs <= 0L || remainingMs >= fadeWindowMs) return 1f
        val linear = (remainingMs.toFloat() / fadeWindowMs.toFloat()).coerceIn(0f, 1f)
        return (linear * linear).coerceIn(0f, 1f)
    }

    /** Short badge text for the now-playing bar (e.g. "15m", "0:42", "End"). */
    fun badgeLabel(state: SleepTimerState): String? = when (state.mode) {
        SleepTimerMode.OFF -> null
        SleepTimerMode.END_OF_TRACK -> "End"
        SleepTimerMode.DURATION -> {
            val totalSeconds = ((state.remainingMs + 999L) / 1_000L).coerceAtLeast(0L)
            if (totalSeconds >= 60L) {
                val mins = (totalSeconds + 59L) / 60L
                "${mins}m"
            } else {
                String.format(Locale.US, "0:%02d", totalSeconds)
            }
        }
    }

    /** Longer countdown string for the sleep timer dialog (e.g. "14:52 remaining"). */
    fun statusText(state: SleepTimerState): String = when (state.mode) {
        SleepTimerMode.OFF -> "Sleep timer is off"
        SleepTimerMode.END_OF_TRACK -> "Will pause at the end of this track"
        SleepTimerMode.DURATION -> {
            val totalSeconds = ((state.remainingMs + 999L) / 1_000L).coerceAtLeast(0L)
            val mins = totalSeconds / 60L
            val secs = totalSeconds % 60L
            val clock = String.format(Locale.US, "%d:%02d", mins, secs)
            if (state.fading) "Fading out · $clock" else "$clock remaining (gentle fade-out)"
        }
    }
}

/**
 * Pure volume-ramp curves for smooth fade-out / fade-in handoffs when transitioning between a pin
 * and a between-pins Sound Trail playlist (or advancing to the next Walk Mode stop).
 */
internal object PlaybackFadeMath {
    const val HANDOFF_FADE_OUT_MS = 650L
    const val HANDOFF_FADE_IN_MS = 650L
    const val HANDOFF_STEPS = 10

    /** Linear gain in `0f..1f` for step `0..steps` while fading out (`step = 0` -> 1f, `steps` -> 0f). */
    fun fadeOutGain(step: Int, steps: Int = HANDOFF_STEPS): Float {
        if (steps <= 0) return 0f
        val progress = (step.toFloat() / steps.toFloat()).coerceIn(0f, 1f)
        val remaining = 1f - progress
        return (remaining * remaining).coerceIn(0f, 1f)
    }

    /** Linear gain in `0f..1f` for step `0..steps` while fading in (`step = 0` -> 0f, `steps` -> 1f). */
    fun fadeInGain(step: Int, steps: Int = HANDOFF_STEPS): Float {
        if (steps <= 0) return 1f
        val progress = (step.toFloat() / steps.toFloat()).coerceIn(0f, 1f)
        return (progress * progress).coerceIn(0f, 1f)
    }
}
